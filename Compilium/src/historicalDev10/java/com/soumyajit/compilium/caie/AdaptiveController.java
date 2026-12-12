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
    }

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
            return context != null && context.matches("[A-Za-z0-9_.-]{1,64}") &&
                    Double.isFinite(frameMs) && frameMs > 0 && frameMs <= 10000 && samples >= 60 &&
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

    public enum State { OBSERVING, APPLIED, RETAINED, COOLDOWN }
    private static final int MAX_ESTIMATES = 128;
    private static final int REGRESSION_CONSECUTIVE_LIMIT = 2;
    private static final int RECOVERY_CONSECUTIVE_LIMIT = 4;
    private static final double RECOVERY_HYSTERESIS_RATIO = 0.85;
    private static final double COUNTERFACTUAL_BLEND_WEIGHT = 0.35;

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
    private final Map<String, Estimate> estimates = new LinkedHashMap<>();
    private final Map<String, Long> actionAppliedAtNanos = new LinkedHashMap<>();
    private final ContextualBanditPolicy bandit = new ContextualBanditPolicy();
    private FrameForecaster forecaster;
    private State state = State.OBSERVING;
    private String context;
    private int count;
    private double weightedSum, weightedP95Sum, weightedP99Sum, weightedStutterSum;
    private double weightedForecastSum, forecastWeightTotal;
    private double weightTotal, baseline, baselineP95, baselineP99, baselineStutter;
    private double minimum = Double.POSITIVE_INFINITY, maximum;
    private long changedAt = Long.MIN_VALUE;
    private long previousEnd = Long.MIN_VALUE;
    private int consecutiveRegressions;
    private int consecutiveUnderTarget;
    private long validObservations;
    private long rejectedObservations;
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

    private static boolean validId(String s) { return s != null && s.matches("[A-Za-z0-9_.-]{1,64}"); }

    /** Called with completed, independent measurement windows, on the action's execution thread. */
    public void tick(Window w, long now) {
        tick(w, null, now);
    }

    /** Called with completed measurement windows and optional normalized context feature vector. */
    public void tick(Window w, double[] features, long now) {
        Objects.requireNonNull(w);
        // A retained action can lose permission while another action is being trialed.
        // Stop the entire experiment because its baseline is no longer comparable.
        for (MultiActionArbiter.Descriptor active : arbiter.activeDescriptors()) {
            if (!active.action().permitted()) {
                rollbackAll(now, "action not permitted");
                return;
            }
        }
        if (action != null && !action.permitted()) {
            rollbackTrial(now, "action not permitted");
            return;
        }
        if (changedAt != Long.MIN_VALUE && now < changedAt) {
            rollbackAll(now, "clock moved backwards");
            return;
        }
        if (state == State.RETAINED) {
            handleRetained(w, features, now);
            return;
        }

        if (!isWindowComparable(w, now)) {
            rejectedObservations++;
            if (state == State.APPLIED) {
                rollbackTrial(now, "measurement contaminated");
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
        boolean noisy = maximum - minimum > average * 0.20;
        resetAccumulator();
        if (noisy) {
            if (state == State.APPLIED) rollbackTrial(now, "noisy measurement");
            else { clearWindow(); setExplanation("noisy baseline"); }
            return;
        }

        if (state == State.OBSERVING) {
            if (average <= targetMs * 1.10) {
                setExplanation("within target");
                return;
            }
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
        if (arbiter.hasActiveActions() && w.frameMs() < targetMs * RECOVERY_HYSTERESIS_RATIO) {
            consecutiveUnderTarget++;
            if (consecutiveUnderTarget >= RECOVERY_CONSECUTIVE_LIMIT) {
                consecutiveUnderTarget = 0;
                MultiActionArbiter.Descriptor target = selectActionForRecovery(w.context(), now);
                if (target != null && arbiter.rollbackGroup(target.conflictGroup())) {
                    actionAppliedAtNanos.remove(target.actionId());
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
        consecutiveUnderTarget = 0;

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
        Action candidate = selectAction(bucket, features);
        if (candidate == null) {
            setExplanation("no permitted action supported by observations");
            return;
        }
        baseline = average;
        baselineP95 = avgP95;
        baselineP99 = avgP99;
        baselineStutter = avgStutter;
        boolean applied;
        try {
            applied = arbiter.beginTrial(candidate.id(), profile.maxQualityBudget());
        } catch (RuntimeException ex) {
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
            setExplanation("evaluating action " + candidate.id());
        } else {
            action = null;
            state = State.COOLDOWN;
            changedAt = now;
            clearWindow();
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
        double rawReward = QualityRewardModel.evaluate(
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
                1.0
        );
        double reward = rawReward * QualityRewardModel.computeDiminishingFactor(arbiter.activeCount());
        String key = context + ":" + action.id();
        if (estimates.containsKey(key) || estimates.size() < MAX_ESTIMATES) {
            estimates.compute(key, (k, old) -> old == null ? new Estimate(1, benefit, 0) : old.add(benefit));
            bandit.recordOutcome(context, action.id(), reward, features);
        }
        if (benefit > Math.max(0.5, effectiveBaseline * 0.05)) {
            arbiter.retainTrial();
            lastRetainedAction = action;
            action = null;
            state = State.RETAINED;
            changedAt = now;
            consecutiveRegressions = 0;
            consecutiveUnderTarget = 0;
            setExplanation("action retained after comparable windows");
        } else {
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
                bandit.recordOutcome(w.context(), descriptor.actionId(), penalty, features);
            }
            arbiter.rollbackGroup(descriptor.conflictGroup());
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
        if (state == State.APPLIED || state == State.RETAINED || arbiter.hasActiveActions()) {
            rollbackAll(now, "disabled");
        } else {
            clearWindow();
        }
    }

    private void rollbackTrial(long now, String why) {
        String rolledBackId = action != null ? action.id() : arbiter.trialActionId();
        try {
            if (arbiter.isTrialInProgress()) {
                arbiter.rollbackTrial();
            } else if (action != null) {
                action.rollback();
            }
        } finally {
            if (rolledBackId != null) {
                actionAppliedAtNanos.remove(rolledBackId);
            }
            action = null;
            state = arbiter.hasActiveActions() ? State.RETAINED : State.COOLDOWN;
            changedAt = now;
            if (!arbiter.hasActiveActions()) {
                clearWindow();
            }
            lastRollbackReason = why;
            setExplanation(why);
        }
    }

    private void rollbackAll(long now, String why) {
        try {
            arbiter.rollbackAll();
        } finally {
            actionAppliedAtNanos.clear();
            action = null;
            lastRetainedAction = null;
            state = State.COOLDOWN;
            changedAt = now;
            consecutiveRegressions = 0;
            consecutiveUnderTarget = 0;
            clearWindow();
            lastRollbackReason = why;
            setExplanation(why);
        }
    }

    private Action selectAction(String bucket, double[] features) {
        Action best = null;
        double bestScore = 0.0;
        double qualityWeight = QualityRewardModel.qualityWeightFor(profile);
        for (int i = 0; i < actions.size(); i++) {
            Action candidate = actions.get(i);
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
                double combined = Math.max(conservative, netUtility);
                if (combined > bestScore && conservative > 0.0) {
                    best = candidate;
                    bestScore = combined;
                }
            }
        }
        if (best != null) return best;
        for (int i = 0; i < actions.size(); i++) {
            int index = (nextCandidate + i) % actions.size();
            Action candidate = actions.get(index);
            Estimate e = estimates.get(bucket + ":" + candidate.id());
            if (arbiter.canTrial(candidate.id(), profile.maxQualityBudget()) && (e == null || e.count() < 3)) {
                nextCandidate = (index + 1) % actions.size();
                return candidate;
            }
        }
        return null;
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
        resetAccumulator();
        previousEnd = Long.MIN_VALUE;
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
        bandit.restore(values);
    }

    public void resetLearning() {
        estimates.clear();
        bandit.clear();
    }
}
