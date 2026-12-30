package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.PerformanceProfile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Single-thread-confined experimental controller. Window times are CPU render intervals, not GPU timings. */
public final class AdaptiveController {
    public static final int MIN_WINDOW_SAMPLES = 60;

    public interface Action {
        String id();
        /** Must include explicit user permission and current capability checks. */
        boolean permitted();
        /** Called on the owner thread. Return true only after a successful reversible change. */
        boolean apply();
        void rollback();

        default String conflictGroup() { return id(); }
        default double qualityCost() { return 0.25; }
        default double switchingCost() { return 0.05; }
        default int levelRank() { return 1; }
        default boolean isQualityReducing() { return qualityCost() > 0.0; }
        /** Returns relevance in [0, 1] for the given context features and classified bottleneck. 0 skips the action. */
        default double contextRelevance(double[] features, WorkloadClassifier.Kind bottleneck) { return 1.0; }
    }

    public record ActionEvidence(
            int observedCount,
            double observedMeanMs,
            double observedStdErrMs,
            double estimatedBenefitMs,
            double confidence
    ) { }

    /** Context is a non-identifying capability/workload bucket, never a world or server identifier. */
    public record Window(
            String context,
            double frameMs,
            int samples,
            long startNanos,
            long endNanos,
            boolean moving,
            boolean gc,
            boolean transition,
            boolean limited,
            double motionWeight,
            double p95Ms,
            double p99Ms,
            double stutterRate,
            double predictedUntreatedMs
    ) {
        public Window(String context, double frameMs, int samples, long startNanos, long endNanos,
                      boolean moving, boolean gc, boolean transition, boolean limited) {
            this(context, frameMs, samples, startNanos, endNanos, moving, gc, transition, limited,
                    moving ? 0.0 : 1.0, frameMs, frameMs, 0.0, Double.NaN);
        }

        public Window(String context, double frameMs, int samples, long startNanos, long endNanos,
                      boolean moving, boolean gc, boolean transition, boolean limited, double motionWeight) {
            this(context, frameMs, samples, startNanos, endNanos, moving, gc, transition, limited,
                    motionWeight, frameMs, frameMs, 0.0, Double.NaN);
        }

        public static Window movementAware(String context, double frameMs, int samples, long startNanos, long endNanos,
                                           double motionWeight, boolean gc, boolean transition, boolean limited) {
            return new Window(context, frameMs, samples, startNanos, endNanos, motionWeight <= 0.0,
                    gc, transition, limited, motionWeight, frameMs, frameMs, 0.0, Double.NaN);
        }

        public static Window movementAware(String context, double frameMs, int samples, long startNanos, long endNanos,
                                           double motionWeight, boolean gc, boolean transition, boolean limited,
                                           double p95Ms, double p99Ms, double stutterRate, double predictedUntreatedMs) {
            return new Window(context, frameMs, samples, startNanos, endNanos, motionWeight <= 0.0,
                    gc, transition, limited, motionWeight, p95Ms, p99Ms, stutterRate, predictedUntreatedMs);
        }

        public boolean valid() {
            return validId(context) &&
                    Double.isFinite(frameMs) && frameMs > 0 && frameMs <= 10000 && samples >= MIN_WINDOW_SAMPLES &&
                    endNanos > startNanos && endNanos - startNanos >= 1_000_000_000L &&
                    Double.isFinite(motionWeight) && motionWeight > 0.0 &&
                    !gc && !transition && !limited;
        }
    }

    public record Estimate(int count, double mean, double m2) {
        public Estimate {
            if (count < 1 || count > 1024 || !Double.isFinite(mean) || !Double.isFinite(m2) || m2 < 0)
                throw new IllegalArgumentException("invalid estimate");
        }
        Estimate add(double x) {
            int n = count >= 1024 ? 512 : count;
            double variance = count >= 1024 ? m2 / 2 : m2;
            double delta = x - mean, next = mean + delta / (n + 1);
            return new Estimate(n + 1, next, variance + delta * (x - next));
        }
    }

    public enum State { OBSERVING, APPLIED, RETAINED, COOLDOWN, DEGRADED }
    private static final int MAX_ESTIMATES = 128;
    private static final int MAX_CONTAMINATED_TRIAL_WINDOWS = 3;
    private static final int REGRESSION_CONSECUTIVE_LIMIT = 2;
    private static final int RECOVERY_CONSECUTIVE_LIMIT = 4;
    private static final double RECOVERY_HYSTERESIS_RATIO = 0.85;
    private static final double COUNTERFACTUAL_BLEND_WEIGHT = 0.35;
    private static final double TRIAL_FEATURE_DRIFT_THRESHOLD = 0.45;

    private final List<Action> actions;
    private final MultiActionArbiter arbiter = new MultiActionArbiter();
    private Action action;
    private Action lastRetainedAction;
    private int nextCandidate;
    private final double targetMs;
    private final PerformanceProfile profile;
    private final long cooldownNanos;
    private final long minDurationNanos;
    private final int requiredWindows;
    private long settlingNanos;
    private final Map<String, Estimate> estimates = new LinkedHashMap<>();
    private final Map<String, Estimate> observedEvidence = new LinkedHashMap<>();
    private final Map<String, Double> latestEstimatedBenefits = new LinkedHashMap<>();
    private final Map<String, Long> actionAppliedAtNanos = new LinkedHashMap<>();
    private final Map<String, Long> actionCooldownUntilNanos = new LinkedHashMap<>();
    private final Map<String, Integer> actionRollbackCounts = new LinkedHashMap<>();
    private final ContextualBanditPolicy bandit = new ContextualBanditPolicy();
    private FrameForecaster forecaster;
    private WorkloadClassifier.Kind currentBottleneck = WorkloadClassifier.Kind.UNKNOWN;
    private State state = State.OBSERVING;
    private String context;
    private int count;
    private double weightedSum, weightedP95Sum, weightedP99Sum, weightedStutterSum;
    private double weightedForecastSum, forecastWeightTotal;
    private double evaluationSpread, baselineSpread;
    private boolean livePolicy;
    private long nextTrial, rollbacks, rejected;
    private int attempts;
    private String lastAction = "none", lastBucket;
    private double referenceMs;
    private String rewardInputs = "none";
    public void enableLivePolicy() { livePolicy = true; }
    public long rollbackCount() { return rollbacks; }
    public long rejectedCount() { return rejected; }
    public String lastAction() { return lastAction; }
    public String rewardInputs() { return rewardInputs; }
    public String progress() { return count + "/" + requiredWindows; }

    private void reject(Action failed, long now) {
        rejected++;
        if (!livePolicy || failed == null) return;
        nextTrial = now + 32_000_000_000L;
        for (Action other : actions) {
            if (other.conflictGroup().equals(failed.conflictGroup()))
                actionCooldownUntilNanos.put(other.id(), now + 90_000_000_000L);
        }
    }

    private double weightTotal, baseline, baselineP95, baselineP99, baselineStutter;
    private double[] baselineFeatures;
    private double minimum = Double.POSITIVE_INFINITY, maximum;
    private long changedAt = Long.MIN_VALUE;
    private long previousEnd = Long.MIN_VALUE;
    private int consecutiveRegressions;
    private int consecutiveUnderTarget;
    private int contaminatedTrialWindows;
    private long validObservations;
    private long rejectedObservations;
    private long settlingWindowsSkipped;
    private String explanation = "collecting baseline";
    private String lastDecisionExplanation = "collecting baseline";
    private String lastRollbackReason = "none";

    public AdaptiveController(Action action, double targetMs) {
        this(List.of(Objects.requireNonNull(action)), targetMs, PerformanceProfile.BALANCED);
    }

    public AdaptiveController(List<Action> actions, double targetMs) {
        this(actions, targetMs, PerformanceProfile.BALANCED);
    }

    /** Registry order is stable; only one experimental trial may be measured at a time. */
    public AdaptiveController(List<Action> actions, double targetMs, PerformanceProfile profile) {
        this.actions = List.copyOf(actions);
        var ids = new HashSet<String>();
        if (this.actions.isEmpty() || this.actions.size() > 32 || this.actions.stream().anyMatch(a -> !validId(a.id()) || !ids.add(a.id())) ||
                !Double.isFinite(targetMs) || targetMs <= 0 || targetMs > 10000)
            throw new IllegalArgumentException("invalid action or target");
        this.targetMs = targetMs;
        this.profile = Objects.requireNonNull(profile);
        this.cooldownNanos = profile.cooldownSeconds() * 1_000_000_000L;
        this.requiredWindows = profile.requiredWindows();
        this.minDurationNanos = Math.max(1_500_000_000L, this.requiredWindows * 1_000_000_000L);
        for (Action candidate : this.actions) {
            arbiter.register(new MultiActionArbiter.Descriptor(
                    candidate.id(),
                    candidate.conflictGroup(),
                    candidate.levelRank(),
                    candidate.qualityCost(),
                    candidate
            ));
        }
    }

    private static final java.util.regex.Pattern VALID_ID = java.util.regex.Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static boolean validId(String s) { return s != null && VALID_ID.matcher(s).matches(); }

    /** Revoke unsafe, quality-disallowed, or user-protected actions without waiting for a measurement window. */
    public boolean revalidatePermissions(long now) {
        if (state == State.DEGRADED) return false;
        List<MultiActionArbiter.Descriptor> activeDescriptors = arbiter.activeDescriptors();
        for (int i = 0; i < activeDescriptors.size(); i++) {
            Action activeAction = activeDescriptors.get(i).action();
            if (!activeAction.permitted() || !isActionAllowedByProfile(activeAction)) {
                rollbackAll(now, isActionAllowedByProfile(activeAction) ? "action not permitted" : "quality-preserving mode");
                return false;
            }
        }
        if (action != null && (!action.permitted() || !isActionAllowedByProfile(action))) {
            rollbackTrial(now, isActionAllowedByProfile(action) ? "action not permitted" : "quality-preserving mode");
            return false;
        }
        return true;
    }

    private boolean isActionAllowedByProfile(Action candidate) {
        return candidate != null && (profile.allowsAdaptiveQualityReductions() || !candidate.isQualityReducing());
    }
    /** Called with completed, independent measurement windows, on the action's execution thread. */
    public void tick(Window w, long now) {
        tick(w, null, now);
    }

    /** Called with completed measurement windows and optional normalized context feature vector. */
    public void tick(Window w, double[] features, long now) {
        Objects.requireNonNull(w);
        if (state == State.DEGRADED) return;
        try { tickSafely(w, features, now); }
        catch (RuntimeException ex) {
            if (!arbiter.hasActiveActions()) throw ex;
            enterDegraded("rollback failed; retry recovery");
        }
    }

    private void tickSafely(Window w, double[] features, long now) {
        if (!revalidatePermissions(now)) return;
        if (changedAt != Long.MIN_VALUE && now < changedAt) {
            rollbackAll(now, "clock moved backwards");
            return;
        }
        if (state == State.RETAINED) {
            handleRetained(w, features, now);
            return;
        }

        // A transient shift or collection during settling is not evaluation evidence.
        if (livePolicy && state == State.APPLIED && w.startNanos() >= changedAt
                && w.startNanos() - changedAt < settlingNanos && w.endNanos() <= now
                && w.endNanos() > w.startNanos() && context.equals(w.context()) && !w.limited()
                && Double.isFinite(w.frameMs()) && w.frameMs() > 0 && w.samples() >= MIN_WINDOW_SAMPLES) {
            settlingWindowsSkipped++;
            previousEnd = w.endNanos();
            setExplanation("settling " + action.id());
            return;
        }
        if (!isWindowComparable(w, now)) {
            rejectedObservations++;
            if (state == State.APPLIED) {
                boolean retryableContamination = livePolicy
                        && context != null && context.equals(w.context())
                        && w.startNanos() >= changedAt && w.endNanos() <= now
                        && (previousEnd == Long.MIN_VALUE || w.startNanos() >= previousEnd)
                        && (w.gc() || w.moving() || w.samples() < MIN_WINDOW_SAMPLES);
                if (retryableContamination) {
                    contaminatedTrialWindows++;
                    if (contaminatedTrialWindows <= MAX_CONTAMINATED_TRIAL_WINDOWS) {
                        previousEnd = Math.max(previousEnd, Math.min(w.endNanos(), now));
                        setExplanation("retrying contaminated window (" + contaminatedTrialWindows
                                + "/" + MAX_CONTAMINATED_TRIAL_WINDOWS + ") " + (action != null ? action.id() : "trial"));
                    } else {
                        rollbackTrial(now, "measurement stayed contaminated (not rejected)", false);
                    }
                } else {
                    rollbackTrial(now, "measurement contaminated");
                }
            } else {
                clearWindow();
            }
            return;
        }
        validObservations++;

        if (state == State.COOLDOWN) {
            if (now - changedAt < cooldownNanos) return;
            state = State.OBSERVING;
        }
        if (state == State.APPLIED && settlingNanos > 0 && w.startNanos() < changedAt + settlingNanos) {
            // Delayed-effect settling window: let the render pipeline stabilize before attributing effect.
            settlingWindowsSkipped++;
            previousEnd = w.endNanos();
            return;
        }
        if (state == State.APPLIED && hasWorkloadFeaturesShifted(features)) {
            rollbackTrial(now, "workload shifted during trial");
            return;
        }
        if (state == State.APPLIED && count == 0) setExplanation("evaluating " + action.id());
        if (context == null) context = w.context();
        previousEnd = w.endNanos();
        double weight = Math.max(0.1, Math.min(1.0, w.motionWeight()));
        accumulateWindowMetrics(w, weight);
        if (count < requiredWindows) return;

        double average = weightedSum / weightTotal;
        double avgP95 = weightedP95Sum / weightTotal;
        double avgP99 = weightedP99Sum / weightTotal;
        double avgStutter = weightedStutterSum / weightTotal;
        double avgCounterfactual = forecastWeightTotal > 0.0 ? weightedForecastSum / forecastWeightTotal : Double.NaN;
        evaluationSpread = maximum - minimum;
        boolean noisy = evaluationSpread > average * 0.20;
        resetAccumulator();
        if (noisy) {
            if (state == State.APPLIED) rollbackTrial(now, "noisy measurement");
            else { clearWindow(); setExplanation("noisy baseline"); }
            return;
        }

        if (state == State.OBSERVING) {
            if (average <= targetMs * 1.10) {
                attempts = 0;
                setExplanation("within target");
                return;
            }
            baselineSpread = evaluationSpread;
            beginTrialFor(context, average, avgP95, avgP99, avgStutter, features, now);
        } else if (state == State.APPLIED) {
            if (now - changedAt < minDurationNanos) return;
            evaluateTrial(average, avgP95, avgP99, avgStutter, avgCounterfactual, features, now);
        }
    }

    private void handleRetained(Window w, double[] features, long now) {
        // The retained action was evaluated in a particular workload context. A new
        // context cannot safely be compared with that baseline or used to penalize it.
        if (isWindowComparable(w, now) && context != null && !context.equals(w.context())) {
            rollbackAll(now, "workload context changed");
            return;
        }
        // Immediately roll back any active action whose permission or external state was revoked.
        for (MultiActionArbiter.Descriptor d : arbiter.activeDescriptors()) {
            if (!d.action().permitted()) {
                arbiter.rollbackGroup(d.conflictGroup());
                actionAppliedAtNanos.remove(d.actionId());
                if (lastRetainedAction == d.action()) {
                    lastRetainedAction = findFallbackRetainedAction();
                }
                if (!arbiter.hasActiveActions()) {
                    state = State.COOLDOWN;
                    changedAt = now;
                    clearWindow();
                }
                lastRollbackReason = "action not permitted";
                setExplanation("action not permitted");
                return;
            }
        }

        // Skip contaminated or out-of-order windows during RETAINED without rolling back,
        // resetting consecutive counters and accumulators so stale streaks do not carry over.
        if (!isWindowComparable(w, now)) {
            rejectedObservations++;
            consecutiveRegressions = 0;
            consecutiveUnderTarget = 0;
            resetAccumulator();
            previousEnd = Math.max(previousEnd, Math.min(w.endNanos(), now));
            return;
        }
        validObservations++;
        previousEnd = w.endNanos();

        // Detect sustained mild or severe regression over 2 consecutive valid windows.
        boolean regressed = w.frameMs() > baseline + Math.max(0.75, baseline * 0.03)
                || (w.frameMs() > targetMs * 1.15 && w.frameMs() > baseline + 0.5);
        if (regressed) {
            consecutiveRegressions++;
            consecutiveUnderTarget = 0;
            if (consecutiveRegressions >= REGRESSION_CONSECUTIVE_LIMIT) {
                consecutiveRegressions = 0;
                rollbackMostSuspected(w, features, now, "sustained regression");
            }
            return;
        }
        consecutiveRegressions = 0;

        // Intelligent quality recovery with hysteresis: score active actions by qualityCost,
        // time since intervention, and learned effectiveness when pressure subsides.
        double recoveryThreshold = targetMs < 12.0 ? targetMs * 0.90 : targetMs * RECOVERY_HYSTERESIS_RATIO;
        if (arbiter.hasActiveActions() && w.frameMs() < recoveryThreshold) {
            consecutiveUnderTarget++;
            if (consecutiveUnderTarget >= RECOVERY_CONSECUTIVE_LIMIT) {
                consecutiveUnderTarget = 0;
                MultiActionArbiter.Descriptor target = selectActionForRecovery(w.context(), now);
                if (target != null && arbiter.rollbackGroup(target.conflictGroup())) {
                    rollbacks++;
                    if (livePolicy) nextTrial = now + 32_000_000_000L;
                    actionAppliedAtNanos.remove(target.actionId());
                    actionCooldownUntilNanos.put(target.actionId(), now + cooldownNanos);
                    changedAt = now;
                    if (lastRetainedAction == target.action()) {
                        lastRetainedAction = findFallbackRetainedAction();
                    }
                    if (!arbiter.hasActiveActions()) {
                        state = State.OBSERVING;
                        clearWindow();
                    }
                    lastRollbackReason = "quality restored as pressure subsided";
                    setExplanation("quality restored as pressure subsided");
                }
            }
            return;
        }
        if (w.frameMs() <= targetMs) {
            if (consecutiveUnderTarget > 0) consecutiveUnderTarget--;
        } else {
            consecutiveUnderTarget = 0;
        }

        // Allow stacking another compatible conflict-group action if pressure remains above target,
        // enforcing context equality and noise checks across the stacking accumulation window.
        if (w.frameMs() > targetMs * 1.10 && now - changedAt >= minDurationNanos) {
            if (context == null) {
                context = w.context();
            } else if (!context.equals(w.context())) {
                resetAccumulator();
                context = w.context();
            }
            double weight = Math.max(0.1, Math.min(1.0, w.motionWeight()));
            accumulateWindowMetrics(w, weight);
            if (count >= requiredWindows) {
                double average = weightedSum / weightTotal;
                double avgP95 = weightedP95Sum / weightTotal;
                double avgP99 = weightedP99Sum / weightTotal;
                double avgStutter = weightedStutterSum / weightTotal;
                boolean noisy = maximum - minimum > average * 0.20;
                resetAccumulator();
                if (!noisy && average > targetMs * 1.10) {
                    beginTrialFor(context, average, avgP95, avgP99, avgStutter, features, now);
                }
            }
        } else {
            resetAccumulator();
        }
    }

    private void accumulateWindowMetrics(Window w, double weight) {
        weightedSum += w.frameMs() * weight;
        double p95 = Double.isFinite(w.p95Ms()) ? w.p95Ms() : w.frameMs();
        double p99 = Double.isFinite(w.p99Ms()) ? w.p99Ms() : p95;
        double stutter = Double.isFinite(w.stutterRate()) ? Math.max(0.0, w.stutterRate()) : 0.0;
        weightedP95Sum += p95 * weight;
        weightedP99Sum += p99 * weight;
        weightedStutterSum += stutter * weight;
        if (Double.isFinite(w.predictedUntreatedMs()) && w.predictedUntreatedMs() > 0.0) {
            weightedForecastSum += w.predictedUntreatedMs() * weight;
            forecastWeightTotal += weight;
        }
        weightTotal += weight;
        count++;
        minimum = Math.min(minimum, w.frameMs());
        maximum = Math.max(maximum, w.frameMs());
    }

    private void beginTrialFor(
            String bucket,
            double average,
            double avgP95,
            double avgP99,
            double avgStutter,
            double[] features,
            long now
    ) {
        if (livePolicy) {
            // Keep quality interventions isolated. Allow two independent zero-cost controls.
            if (arbiter.activeQualityBudgetUsed() > 0 || arbiter.activeCount() >= 2) { setExplanation("holding proven action"); return; }
            if (nextTrial != 0 && now < nextTrial) { setExplanation("post-action dwell"); return; }
            if (!bucket.equals(lastBucket) || Math.abs(average - referenceMs) > referenceMs * .25) {
                attempts = 0;
                referenceMs = average;
                lastBucket = bucket;
            }
            if (attempts >= 3) { setExplanation("persistent deficit, awaiting workload change"); return; }
        }
        Action candidate = selectAction(bucket, features, now);
        if (candidate == null) {
            setExplanation("no permitted action supported by observations");
            return;
        }
        lastAction = candidate.id();
        attempts++;
        rewardInputs = "pending";
        baseline = average;
        baselineP95 = avgP95;
        baselineP99 = avgP99;
        baselineStutter = avgStutter;
        baselineFeatures = features != null ? features.clone() : null;
        boolean applied;
        try {
            applied = arbiter.beginTrial(candidate.id(), profile.maxQualityBudget(), now);
        } catch (RuntimeException ex) {
            reject(candidate, now);
            if (arbiter.hasActiveActions()) {
                enterDegraded("action failed and rollback failed; retry recovery");
                return;
            }
            action = null;
            state = State.COOLDOWN;
            changedAt = now;
            clearWindow();
            lastRollbackReason = "action failed";
            setExplanation("action failed");
            return;
        }
        if (applied) {
            action = candidate;
            actionAppliedAtNanos.put(candidate.id(), now);
            state = State.APPLIED;
            changedAt = now;
            consecutiveRegressions = 0;
            consecutiveUnderTarget = 0;
            contaminatedTrialWindows = 0;
            setExplanation((settlingNanos > 0 ? "settling " : "evaluating action ") + candidate.id());
        } else {
            action = null;
            state = State.COOLDOWN;
            changedAt = now;
            clearWindow();
            reject(candidate, now);
            lastRollbackReason = "action unavailable";
            setExplanation("action unavailable");
        }
    }

    private void evaluateTrial(
            double average,
            double avgP95,
            double avgP99,
            double avgStutter,
            double avgCounterfactual,
            double[] features,
            long now
    ) {
        double effectiveBaseline = computeCounterfactualBaseline(baseline, avgCounterfactual);
        double benefit = effectiveBaseline - average;
        double spreadRatio = Math.max(0.0, Math.max(evaluationSpread, baselineSpread) / Math.max(1.0, average));
        double comparisonConfidence = Math.max(0.25, Math.min(1.0, 1.0 - spreadRatio * 2.5));
        double rawReward = QualityRewardModel.evaluateWithConfidence(
                effectiveBaseline,
                average,
                baselineP95,
                avgP95,
                baselineP99,
                avgP99,
                baselineStutter,
                avgStutter,
                action.qualityCost(),
                action.switchingCost(),
                profile.tailLatencyWeight(),
                QualityRewardModel.qualityWeightFor(profile),
                1.0,
                comparisonConfidence
        );
        double reward = rawReward * QualityRewardModel.computeDiminishingFactor(arbiter.activeCount());
        double observedBenefit = baseline - average;
        rewardInputs = "base=" + baseline + ",eval=" + average + ",p95=" + baselineP95 + "/" + avgP95
                + ",p99=" + baselineP99 + "/" + avgP99 + ",stutter=" + baselineStutter + "/" + avgStutter
                + ",quality=" + action.qualityCost() + ",switch=" + action.switchingCost()
                + ",confidence=" + comparisonConfidence + ",reward=" + reward;
        String key = context + ":" + action.id();
        if (estimates.containsKey(key) || estimates.size() < MAX_ESTIMATES) {
            estimates.compute(key, (k, old) -> old == null ? new Estimate(1, benefit, 0) : old.add(benefit));
            observedEvidence.compute(key, (k, old) -> old == null ? new Estimate(1, observedBenefit, 0) : old.add(observedBenefit));
            latestEstimatedBenefits.put(key, benefit);
            bandit.recordOutcome(context, action.id(), reward, baselineFeatures);
        }
        double p99Gain = (Double.isFinite(baselineP99) && Double.isFinite(avgP99)) ? (baselineP99 - avgP99) : 0.0;
        boolean meanImproved = benefit > Math.max(0.4, effectiveBaseline * 0.05);
        boolean tailImproved = p99Gain > Math.max(2.0, baselineP99 * 0.15) && benefit >= -0.15;
        if (rawReward > 0.0 && (meanImproved || tailImproved)
                && (!livePolicy || observedBenefit > Math.max(0.4, Math.max(baselineSpread, evaluationSpread))
                    || (tailImproved && observedBenefit >= 0 && comparisonConfidence >= .8))) {
            actionRollbackCounts.remove(action.id());
            arbiter.retainTrial();
            lastRetainedAction = action;
            action = null;
            state = State.RETAINED;
            changedAt = now;
            consecutiveRegressions = 0;
            consecutiveUnderTarget = 0;
            contaminatedTrialWindows = 0;
            setExplanation("action retained after comparable windows");
        } else {
            int failures = actionRollbackCounts.merge(action.id(), 1, Integer::sum);
            long backoff = cooldownNanos * (1L << Math.min(2, failures - 1));
            actionCooldownUntilNanos.put(action.id(), now + backoff);
            rollbackTrial(now, "insufficient observed benefit");
        }
    }

    private double computeCounterfactualBaseline(double measuredBaseline, double windowCounterfactual) {
        double cf = windowCounterfactual;
        double weight = COUNTERFACTUAL_BLEND_WEIGHT;
        if (!Double.isFinite(cf) || cf <= 0.0) {
            if (forecaster != null && forecaster.observations() > 0) {
                double pred = forecaster.forecast().millis();
                if (Double.isFinite(pred) && pred > 0.0) {
                    cf = pred;
                    weight = COUNTERFACTUAL_BLEND_WEIGHT * Math.max(0.0, Math.min(1.0, forecaster.confidence()));
                }
            }
        }
        if (!Double.isFinite(cf) || cf <= 0.0 || weight <= 0.0) {
            return measuredBaseline;
        }
        return (1.0 - weight) * measuredBaseline + weight * cf;
    }

    private void rollbackMostSuspected(Window w, double[] features, long now, String reason) {
        Action target = lastRetainedAction;
        MultiActionArbiter.Descriptor descriptor = null;
        if (target != null && arbiter.isActionActive(target.id())) {
            descriptor = findDescriptor(target.id());
        }
        if (descriptor == null) {
            descriptor = arbiter.highestQualityCostActive();
        }
        if (descriptor != null) {
            double penalty = QualityRewardModel.evaluate(
                    baseline,
                    w.frameMs(),
                    baselineP95,
                    w.p95Ms(),
                    baselineP99,
                    w.p99Ms(),
                    baselineStutter,
                    w.stutterRate(),
                    descriptor.qualityCost(),
                    descriptor.action().switchingCost(),
                    profile.tailLatencyWeight(),
                    QualityRewardModel.qualityWeightFor(profile),
                    1.0
            );
            String key = w.context() + ":" + descriptor.actionId();
            if (estimates.containsKey(key) || estimates.size() < MAX_ESTIMATES) {
                estimates.compute(key, (k, old) -> old == null ? new Estimate(1, penalty, 0) : old.add(penalty));
                observedEvidence.compute(key, (k, old) -> old == null ? new Estimate(1, baseline - w.frameMs(), 0) : old.add(baseline - w.frameMs()));
                latestEstimatedBenefits.put(key, penalty);
                bandit.recordOutcome(w.context(), descriptor.actionId(), penalty, features);
            }
            actionCooldownUntilNanos.put(descriptor.actionId(), now + (cooldownNanos * 2L));
            arbiter.rollbackGroup(descriptor.conflictGroup());
            rollbacks++;
            reject(descriptor.action(), now);
            actionAppliedAtNanos.remove(descriptor.actionId());
        }
        lastRetainedAction = findFallbackRetainedAction();
        lastRollbackReason = reason;
        setExplanation(reason);
        if (!arbiter.hasActiveActions()) {
            state = State.COOLDOWN;
            changedAt = now;
            clearWindow();
        }
    }

    private boolean isWindowComparable(Window w, long now) {
        return w.valid() && w.endNanos() <= now
                && (previousEnd == Long.MIN_VALUE || (w.startNanos() >= previousEnd && w.startNanos() - previousEnd <= 5_000_000_000L))
                && (state != State.APPLIED || w.startNanos() >= changedAt)
                && (state == State.RETAINED || context == null || context.equals(w.context()));
    }

    public void disable(long now) {
        if (state == State.APPLIED || state == State.RETAINED || state == State.DEGRADED || arbiter.hasActiveActions()) {
            rollbackAll(now, "disabled");
        } else {
            clearWindow();
        }
    }

    private void enterDegraded(String why) {
        state = State.DEGRADED;
        lastRollbackReason = why;
        setExplanation(why);
    }

    /** Retry failed reversals on the controller's owner thread. No new actions are
     * selected while degraded. False means one or more reversals still failed. */
    public boolean retryRollback(long now) {
        rollbackAll(now, "manual recovery");
        return state != State.DEGRADED;
    }

    private void rollbackTrial(long now, String why) {
        rollbackTrial(now, why, true);
    }

    private void rollbackTrial(long now, String why, boolean penalize) {
        String id = action != null ? action.id() : arbiter.trialActionId();
        try {
            if (arbiter.isTrialInProgress()) arbiter.rollbackTrial();
            else if (action != null) action.rollback();
        } catch (RuntimeException ex) {
            enterDegraded("rollback failed; retry recovery");
            return;
        }
        if (penalize) reject(action, now);
        rollbacks++;
        if (id != null) actionAppliedAtNanos.remove(id);
        action = null;
        contaminatedTrialWindows = 0;
        state = arbiter.hasActiveActions() ? State.RETAINED : State.COOLDOWN;
        changedAt = now;
        if (!arbiter.hasActiveActions()) clearWindow();
        lastRollbackReason = why;
        setExplanation(why);
    }

    private void rollbackAll(long now, String why) {
        int owned = arbiter.activeCount();
        try { arbiter.rollbackAll(); }
        catch (RuntimeException ex) {
            enterDegraded("rollback failed; retry recovery");
            return;
        }
        rollbacks += owned;
        if (livePolicy && owned > 0) nextTrial = now + 32_000_000_000L;
        actionAppliedAtNanos.clear();
        action = null;
        lastRetainedAction = null;
        state = State.COOLDOWN;
        changedAt = now;
        consecutiveRegressions = 0;
        consecutiveUnderTarget = 0;
        contaminatedTrialWindows = 0;
        clearWindow();
        lastRollbackReason = why;
        setExplanation(why);
    }

    /** Opt-in trace only, bounded by registry size. No game or player identifiers. */
    public String eligibility(long now, double[] features) {
        StringBuilder result = new StringBuilder();
        for (Action a : actions) {
            String reason = arbiter.isActionActive(a.id()) ? "active"
                    : !isActionAllowedByProfile(a) ? "profile"
                    : !a.permitted() ? "permission/capability/pressure"
                    : isActionInCooldown(a.id(), now) ? "backoff"
                    : clampRelevance(a.contextRelevance(features, currentBottleneck)) <= 0 ? "irrelevant"
                    : !arbiter.canTrial(a.id(), profile.maxQualityBudget()) ? "conflict/budget" : "candidate";
            result.append(a.id()).append('=').append(reason).append(' ');
        }
        return result.toString();
    }

    private Action selectAction(String bucket, double[] features, long now) {
        Action best = null;
        double bestScore = 0.0;
        double qualityWeight = QualityRewardModel.qualityWeightFor(profile);
        for (int i = 0; i < actions.size(); i++) {
            Action candidate = actions.get(i);
            if (!candidate.permitted() || !isActionAllowedByProfile(candidate)) continue;
            if (livePolicy && arbiter.hasActiveActions() && candidate.isQualityReducing()) continue;
            if (isActionInCooldown(candidate.id(), now)) continue;
            double relevance = clampRelevance(candidate.contextRelevance(features, currentBottleneck));
            if (relevance <= 0.0) continue;
            if (!arbiter.canTrial(candidate.id(), profile.maxQualityBudget())) continue;
            Estimate e = estimates.get(bucket + ":" + candidate.id());
            if (e != null && e.count() >= 3) {
                double netUtility = bandit.scoreNetUtility(
                        bucket,
                        candidate.id(),
                        candidate.qualityCost(),
                        candidate.switchingCost(),
                        true,
                        features,
                        profile.explorationWeight(),
                        profile.maxQualityBudget(),
                        profile.explorationWeight() > 0.0,
                        qualityWeight
                );
                if (netUtility <= 0.0) {
                    continue;
                }
                double conservative = e.mean() - 2 * Math.sqrt(e.m2() / (e.count() - 1) / e.count());
                double combined = Math.max(conservative, netUtility) * relevance;
                if (combined > bestScore && conservative > 0.0) {
                    best = candidate;
                    bestScore = combined;
                }
            }
        }
        if (best != null) return best;
        Action bestExplore = null;
        double bestExploreRel = 0.0;
        int bestExploreIndex = -1;
        for (int i = 0; i < actions.size(); i++) {
            int index = (nextCandidate + i) % actions.size();
            Action candidate = actions.get(index);
            if (!candidate.permitted() || !isActionAllowedByProfile(candidate)) continue;
            if (livePolicy && arbiter.hasActiveActions() && candidate.isQualityReducing()) continue;
            if (isActionInCooldown(candidate.id(), now)) continue;
            double relevance = clampRelevance(candidate.contextRelevance(features, currentBottleneck));
            if (relevance <= 0.0) continue;
            Estimate e = estimates.get(bucket + ":" + candidate.id());
            if (arbiter.canTrial(candidate.id(), profile.maxQualityBudget()) && (e == null || e.count() < 3)) {
                if (bestExplore == null || relevance > bestExploreRel) {
                    bestExplore = candidate;
                    bestExploreRel = relevance;
                    bestExploreIndex = index;
                }
            }
        }
        if (bestExplore != null) {
            nextCandidate = (bestExploreIndex + 1) % actions.size();
            return bestExplore;
        }
        return null;
    }

    private static double clampRelevance(double relevance) {
        return Double.isFinite(relevance) ? Math.max(0.0, Math.min(1.0, relevance)) : 0.0;
    }

    public void setBottleneck(WorkloadClassifier.Kind bottleneck) {
        this.currentBottleneck = bottleneck != null ? bottleneck : WorkloadClassifier.Kind.UNKNOWN;
    }

    public WorkloadClassifier.Kind currentBottleneck() {
        return currentBottleneck;
    }

    private boolean isActionInCooldown(String actionId, long now) {
        Long until = actionCooldownUntilNanos.get(actionId);
        return until != null && now < until;
    }

    private boolean hasWorkloadFeaturesShifted(double[] features) {
        if (features == null || baselineFeatures == null || features.length != baselineFeatures.length) {
            return false;
        }
        // Only compare exogenous workload/environment features (particle rate [4], entity load [5],
        // shader state [7]), never frame-time outcome features [0..2] which are expected to improve.
        double maxDrift = 0.0;
        for (int i = 4; i < features.length; i++) {
            if (i == 6) continue; // ignore heapFraction fluctuations
            double a = baselineFeatures[i];
            double b = features[i];
            if (Double.isFinite(a) && Double.isFinite(b)) {
                maxDrift = Math.max(maxDrift, Math.abs(b - a));
            }
        }
        return maxDrift > TRIAL_FEATURE_DRIFT_THRESHOLD;
    }

    private MultiActionArbiter.Descriptor selectActionForRecovery(String ctx, long now) {
        List<MultiActionArbiter.Descriptor> active = arbiter.activeDescriptors();
        MultiActionArbiter.Descriptor best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < active.size(); i++) {
            MultiActionArbiter.Descriptor d = active.get(i);
            long appliedAt = actionAppliedAtNanos.getOrDefault(d.actionId(), changedAt);
            double ageSec = (appliedAt != Long.MIN_VALUE && now >= appliedAt)
                    ? (now - appliedAt) / 1_000_000_000.0
                    : 0.0;
            Estimate e = ctx != null ? estimates.get(ctx + ":" + d.actionId()) : null;
            double effectiveness = (e != null && e.count() > 0) ? Math.max(0.0, e.mean()) : 0.0;
            double ageBonus = Math.min(2.0, ageSec / 30.0);
            double score = d.qualityCost() * 2.0 + ageBonus - 0.25 * effectiveness;
            if (best == null
                    || score > bestScore
                    || (score == bestScore && d.qualityCost() > best.qualityCost())
                    || (score == bestScore && d.qualityCost() == best.qualityCost() && d.levelRank() > best.levelRank())) {
                best = d;
                bestScore = score;
            }
        }
        return best;
    }

    public void setForecaster(FrameForecaster forecaster) {
        this.forecaster = forecaster;
    }

    private MultiActionArbiter.Descriptor findDescriptor(String actionId) {
        for (MultiActionArbiter.Descriptor d : arbiter.activeDescriptors()) {
            if (d.actionId().equals(actionId)) {
                return d;
            }
        }
        return null;
    }

    private Action findFallbackRetainedAction() {
        List<MultiActionArbiter.Descriptor> active = arbiter.activeDescriptors();
        return active.isEmpty() ? null : active.get(active.size() - 1).action();
    }

    private void resetAccumulator() {
        weightedSum = 0;
        weightedP95Sum = 0;
        weightedP99Sum = 0;
        weightedStutterSum = 0;
        weightedForecastSum = 0;
        forecastWeightTotal = 0;
        weightTotal = 0;
        count = 0;
        minimum = Double.POSITIVE_INFINITY;
        maximum = 0;
    }

    private void clearWindow() {
        context = null;
        baselineFeatures = null;
        resetAccumulator();
        previousEnd = Long.MIN_VALUE;
        contaminatedTrialWindows = 0;
    }

    public void setSettlingNanos(long settlingNanos) {
        if (settlingNanos < 0) throw new IllegalArgumentException("settlingNanos must be >= 0");
        this.settlingNanos = settlingNanos;
    }

    public long settlingNanos() { return settlingNanos; }
    public long settlingWindowsSkipped() { return settlingWindowsSkipped; }
    public List<MultiActionArbiter.OwnershipToken> activeOwnershipTokens() { return arbiter.activeTokens(); }
    public MultiActionArbiter.OwnershipToken ownershipTokenFor(String actionId) { return arbiter.tokenFor(actionId); }
    public long currentGeneration() { return arbiter.currentGeneration(); }

    public void resetForLifecycleTransition(long now, String reason) {
        String why = (reason == null || reason.isBlank()) ? "lifecycle transition" : reason;
        if (state == State.APPLIED || state == State.RETAINED || state == State.DEGRADED || arbiter.hasActiveActions()) {
            rollbackAll(now, why);
        } else {
            clearWindow();
            setExplanation(why);
        }
    }

    /** Start a fresh baseline after a severe discontinuity, retaining learned estimates. */
    public void restartObservation(long now, String reason) {
        resetForLifecycleTransition(now, reason);
        if (state == State.DEGRADED) return;
        state = State.OBSERVING;
        changedAt = Long.MIN_VALUE;
        if (!livePolicy) actionCooldownUntilNanos.clear();
        actionRollbackCounts.clear();
        currentBottleneck = WorkloadClassifier.Kind.UNKNOWN;
    }

    public Map<String, ActionEvidence> evidenceSnapshot() {
        if (estimates.isEmpty() && observedEvidence.isEmpty()) {
            return Map.of();
        }
        Map<String, ActionEvidence> out = new LinkedHashMap<>();
        for (Map.Entry<String, Estimate> entry : estimates.entrySet()) {
            String key = entry.getKey();
            Estimate est = entry.getValue();
            Estimate obs = observedEvidence.getOrDefault(key, est);
            double stdErr = obs.count() > 1
                    ? Math.sqrt(obs.m2() / (obs.count() - 1) / obs.count())
                    : 0.0;
            double confidence = Math.min(1.0, obs.count() / 5.0) * (1.0 / (1.0 + Math.max(0.0, stdErr)));
            double latestEst = latestEstimatedBenefits.getOrDefault(key, est.mean());
            out.put(key, new ActionEvidence(obs.count(), obs.mean(), stdErr, latestEst, confidence));
        }
        return Map.copyOf(out);
    }

    private void setExplanation(String text) {
        this.explanation = text;
        this.lastDecisionExplanation = text;
    }

    public String activeActionId() {
        if (action != null) return action.id();
        if (lastRetainedAction != null && arbiter.isActionActive(lastRetainedAction.id())) {
            return lastRetainedAction.id();
        }
        List<MultiActionArbiter.Descriptor> active = arbiter.activeDescriptors();
        return active.isEmpty() ? "none" : active.get(0).actionId();
    }

    public List<String> activeActionIds() {
        List<MultiActionArbiter.Descriptor> active = arbiter.activeDescriptors();
        if (active.isEmpty()) return List.of();
        List<String> ids = new ArrayList<>(active.size());
        for (MultiActionArbiter.Descriptor d : active) {
            ids.add(d.actionId());
        }
        return List.copyOf(ids);
    }

    public State state() { return state; }
    public double activeQualityBudgetUsed() { return arbiter.activeQualityBudgetUsed(); }
    public String explanation() { return explanation; }
    public String lastDecisionExplanation() { return lastDecisionExplanation; }
    public String lastRollbackReason() { return lastRollbackReason; }
    public long validObservations() { return validObservations; }
    public long rejectedObservations() { return rejectedObservations; }
    public Map<String, Estimate> snapshot() { return Map.copyOf(estimates); }

    public void restore(Map<String, Estimate> values) {
        Objects.requireNonNull(values);
        if (values.size() > MAX_ESTIMATES) throw new IllegalArgumentException("too many estimates");
        for (Map.Entry<String, Estimate> e : values.entrySet())
            if (e.getKey() == null || !e.getKey().matches("[A-Za-z0-9_.-]{1,64}:[A-Za-z0-9_.-]{1,64}") || e.getValue() == null)
                throw new IllegalArgumentException("invalid estimate key");
        estimates.clear();
        estimates.putAll(values);
        observedEvidence.clear();
        observedEvidence.putAll(values);
        latestEstimatedBenefits.clear();
        bandit.restore(values);
    }

    public void resetLearning() {
        estimates.clear();
        observedEvidence.clear();
        latestEstimatedBenefits.clear();
        actionCooldownUntilNanos.clear();
        attempts = 0;
        lastBucket = null;
        bandit.clear();
    }
}
