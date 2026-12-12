package com.soumyajit.compilium.benchmark;

import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.FeaturePipeline;
import com.soumyajit.compilium.caie.FrameForecaster;
import com.soumyajit.compilium.caie.QualityRewardModel;
import com.soumyajit.compilium.caie.RegimeDetector;
import com.soumyajit.compilium.config.PerformanceProfile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * Offline synthetic trace-replay laboratory (TraceLab 3.0) for CAIE policies.
 * Compares NONE, STATIC, THRESHOLD, SIM_STATIONARY (stationary-only), SIM_MOVEMENT (movement-aware single-action),
 * SIM_CONTEXTUAL (FeaturePipeline + RegimeDetector + ContextualBanditPolicy + MultiActionArbiter + QualityRewardModel),
 * and SIM_FORECAST (DEV7 + FrameForecaster counterfactual predictions + tail/stutter-aware Window telemetry).
 * Simulator assumptions: 1 s windows (60 frames/window), additive action effects, synthetic noise; not game data.
 */
public final class AdaptiveTraceLab {
    private static final long SECOND = 1_000_000_000L;
    private static final double TARGET_MS = 16.67;
    private static final int FRAMES_PER_WINDOW = 60;
    private static final double STUTTER_THRESHOLD_MS = Math.max(25.0, TARGET_MS * 1.65);

    public enum Policy { NONE, STATIC, THRESHOLD, SIM_STATIONARY, SIM_MOVEMENT, SIM_CONTEXTUAL, SIM_FORECAST }

    public record Result(double meanMs, int switches, int activeWindows, int learned, int failures) { }

    public record DetailedResult(
            Policy policy,
            String scenario,
            double meanMs,
            double p95Ms,
            double p99Ms,
            int stutterCount,
            int switches,
            int activeWindows,
            double cumulativeQualityCost,
            int qualityLossWindows,
            int qualityRecoveryLatency,
            int incorrectInterventions,
            int learned,
            int failures,
            double computeMicrosPerTick
    ) { }

    public record FrontierPoint(
            PerformanceProfile profile,
            double qualityBudget,
            Policy policy,
            double avgMeanGainMs,
            double avgP95GainMs,
            double avgStutterReductionPct,
            double totalQualityCost,
            double gainPerQualityUnit,
            double meanQScore,
            int totalBadInterventions
    ) { }

    /**
     * Specification for a deterministic multi-action trace-replay scenario.
     */
    public record ScenarioSpec(
            String name,
            boolean heldOut,
            int windows,
            double[] baselineMs,
            double[] motionWeight,
            boolean[] contaminated,
            boolean[] transition,
            boolean[] permitted,
            double[] tailSpikeProb,
            double[] tailSpikeMs,
            double[] noiseSigmaMs,
            double[] particleRate,
            int[] entityCount,
            int[] blockEntityCount,
            boolean[] shadersActive,
            List<ActionSpec> actions
    ) {
        public ScenarioSpec(
                String name,
                boolean heldOut,
                int windows,
                double[] baselineMs,
                double[] motionWeight,
                boolean[] contaminated,
                boolean[] transition,
                boolean[] permitted,
                double[] tailSpikeProb,
                double[] tailSpikeMs,
                double[] noiseSigmaMs,
                double[] particleRate,
                int[] entityCount,
                List<ActionSpec> actions
        ) {
            this(name, heldOut, windows, baselineMs, motionWeight, contaminated, transition, permitted,
                    tailSpikeProb, tailSpikeMs, noiseSigmaMs, particleRate, entityCount,
                    defaultBlockEntities(windows), new boolean[windows], actions);
        }
    }

    private static int[] defaultBlockEntities(int windows) {
        int[] be = new int[windows];
        Arrays.fill(be, 24);
        return be;
    }

    /**
     * Specification for a simulated adaptive action and its per-window effect trace.
     */
    public record ActionSpec(
            String id,
            String conflictGroup,
            double qualityCost,
            double switchingCost,
            int levelRank,
            double[] effectMs,
            double tailMitigationFraction
    ) { }

    private static final class Action implements AdaptiveController.Action {
        private final String id;
        private final String conflictGroup;
        private final double qualityCost;
        private final double switchingCost;
        private final int levelRank;
        boolean active;
        boolean allowed = true;
        boolean failNext;
        int switches;
        int failures;

        Action() {
            this("simulated_particle_budget", "particles", 0.25, 0.05, 1);
        }

        Action(String id, String conflictGroup, double qualityCost, double switchingCost, int levelRank) {
            this.id = id;
            this.conflictGroup = conflictGroup;
            this.qualityCost = qualityCost;
            this.switchingCost = switchingCost;
            this.levelRank = levelRank;
        }

        @Override public String id() { return id; }
        @Override public String conflictGroup() { return conflictGroup; }
        @Override public double qualityCost() { return qualityCost; }
        @Override public double switchingCost() { return switchingCost; }
        @Override public int levelRank() { return levelRank; }
        @Override public boolean permitted() { return allowed; }

        @Override
        public boolean apply() {
            if (failNext) {
                failNext = false;
                failures++;
                return false;
            }
            if (!active) switches++;
            active = true;
            return true;
        }

        @Override
        public void rollback() {
            if (active) switches++;
            active = false;
        }
    }

    public static Result replay(double[] baseline, double[] effect, boolean[] contaminated,
                                boolean[] permitted, Policy policy, long seed) {
        double[] motion = new double[baseline.length];
        Arrays.fill(motion, 1.0);
        return replay(baseline, effect, contaminated, permitted, motion, policy, seed);
    }

    public static Result replay(double[] baseline, double[] effect, boolean[] contaminated,
                                boolean[] permitted, double[] motionWeight, Policy policy, long seed) {
        int n = baseline.length;
        if (n == 0 || effect.length != n || contaminated.length != n || permitted.length != n || motionWeight.length != n) {
            throw new IllegalArgumentException("trace arrays must have equal nonzero length");
        }
        Action action = new Action();
        PerformanceProfile profile = (policy == Policy.SIM_MOVEMENT || policy == Policy.SIM_CONTEXTUAL || policy == Policy.SIM_FORECAST)
                ? PerformanceProfile.PERFORMANCE
                : PerformanceProfile.BALANCED;
        AdaptiveController controller = new AdaptiveController(List.of(action), TARGET_MS, profile);
        boolean featurePolicy = policy == Policy.SIM_CONTEXTUAL || policy == Policy.SIM_FORECAST;
        FeaturePipeline pipeline = featurePolicy ? new FeaturePipeline(128) : null;
        RegimeDetector regimeDetector = featurePolicy ? new RegimeDetector() : null;
        FrameForecaster forecaster = policy == Policy.SIM_FORECAST ? new FrameForecaster() : null;
        if (forecaster != null) {
            controller.setForecaster(forecaster);
        }
        double[] featureBuffer = featurePolicy ? new double[FeaturePipeline.FEATURE_COUNT] : null;

        Random random = new Random(seed);
        double sum = 0.0;
        int active = 0;
        for (int i = 0; i < n; i++) {
            if (!Double.isFinite(baseline[i]) || baseline[i] <= 0 || !Double.isFinite(effect[i])) {
                throw new IllegalArgumentException("invalid trace value");
            }
            action.allowed = permitted[i];
            if (policy == Policy.STATIC || policy == Policy.THRESHOLD) {
                boolean want = action.allowed && (policy == Policy.STATIC || baseline[i] > 20.0);
                if (want && !action.active) action.apply();
                if (!want && action.active) action.rollback();
            }
            double measured = Math.max(0.01, baseline[i] - (action.active ? effect[i] : 0.0) + random.nextGaussian() * 0.1);
            sum += measured;
            if (action.active) active++;

            if (policy == Policy.SIM_STATIONARY || policy == Policy.SIM_MOVEMENT || featurePolicy) {
                long end = (i + 1L) * SECOND;
                double weight = policy == Policy.SIM_STATIONARY ? (motionWeight[i] < 0.99 ? 0.0 : 1.0) : motionWeight[i];
                if (featurePolicy) {
                    for (int f = 0; f < FRAMES_PER_WINDOW; f++) {
                        double frameMs = Math.max(0.5, measured + random.nextGaussian() * 0.05);
                        pipeline.recordFrame(frameMs);
                        if (forecaster != null && !action.active) {
                            forecaster.observe(frameMs);
                        }
                    }
                    FeaturePipeline.MutableFeatures mf = pipeline.extractInto(
                            TARGET_MS, 80.0, 90, 20, Math.max(0.0, 1.0 - weight),
                            0.45, contaminated[i] ? 1L : 0L, false, contaminated[i] ? 0.2 : 1.0, featureBuffer);
                    RegimeDetector.Status regimeStatus = regimeDetector.observe(mf.meanMs(), mf.madMs());
                    if (forecaster != null && regimeStatus.shiftDetected()) {
                        forecaster.notifyRegimeShift();
                    }
                    AdaptiveController.Window window;
                    if (policy == Policy.SIM_FORECAST) {
                        double predictedUntreatedMs = forecastUntreatedMs(forecaster);
                        window = AdaptiveController.Window.movementAware(
                                "synthetic", measured, 120, end - SECOND, end, weight,
                                contaminated[i], false, false,
                                mf.p95Ms(), mf.p99Ms(), mf.stutterRate(), predictedUntreatedMs);
                    } else {
                        window = AdaptiveController.Window.movementAware(
                                "synthetic", measured, 120, end - SECOND, end, weight, contaminated[i], false, false);
                    }
                    controller.tick(window, featureBuffer, end);
                } else {
                    AdaptiveController.Window window = AdaptiveController.Window.movementAware(
                            "synthetic", measured, 120, end - SECOND, end, weight, contaminated[i], false, false);
                    controller.tick(window, end);
                }
            }
        }
        int learned = controller.snapshot().values().stream().mapToInt(AdaptiveController.Estimate::count).sum();
        controller.disable((n + 1L) * SECOND);
        if (action.active) action.rollback();
        return new Result(sum / n, action.switches, active, learned, action.failures);
    }

    private static double forecastUntreatedMs(FrameForecaster forecaster) {
        if (forecaster == null || forecaster.observations() <= 0 || forecaster.confidence() <= 0.0) {
            return Double.NaN;
        }
        return forecaster.isEnsembleBetter() ? forecaster.ensembleForecast() : forecaster.forecast().millis();
    }

    /**
     * Evaluates a single {@link Policy} on a {@link ScenarioSpec} with full frame-level tail/stutter,
     * quality cost, recovery latency, and compute overhead metrics.
     */
    public static DetailedResult evaluateScenario(ScenarioSpec scenario, Policy policy, long seed) {
        PerformanceProfile defaultProfile = (policy == Policy.SIM_MOVEMENT || policy == Policy.SIM_CONTEXTUAL || policy == Policy.SIM_FORECAST)
                ? PerformanceProfile.PERFORMANCE
                : PerformanceProfile.BALANCED;
        return evaluateScenario(scenario, policy, defaultProfile, seed);
    }

    /**
     * Evaluates a single {@link Policy} on a {@link ScenarioSpec} under an explicit {@link PerformanceProfile}
     * quality budget, enabling quality-matched frontier comparisons.
     */
    public static DetailedResult evaluateScenario(ScenarioSpec scenario, Policy policy, PerformanceProfile profile, long seed) {
        Objects.requireNonNull(scenario);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(profile);
        int n = scenario.windows();
        List<Action> actions = buildActionsForPolicy(scenario, policy);
        AdaptiveController controller = new AdaptiveController(
                actions.stream().<AdaptiveController.Action>map(a -> a).toList(),
                TARGET_MS,
                profile
        );
        boolean featurePolicy = policy == Policy.SIM_CONTEXTUAL || policy == Policy.SIM_FORECAST;
        FeaturePipeline pipeline = featurePolicy ? new FeaturePipeline(128) : null;
        RegimeDetector regimeDetector = featurePolicy ? new RegimeDetector() : null;
        FrameForecaster forecaster = policy == Policy.SIM_FORECAST ? new FrameForecaster() : null;
        if (forecaster != null) {
            controller.setForecaster(forecaster);
        }
        double[] featureBuffer = featurePolicy ? new double[FeaturePipeline.FEATURE_COUNT] : null;

        Random random = new Random(seed);
        double[] allFrames = new double[n * FRAMES_PER_WINDOW];
        int frameIdx = 0;
        double frameSum = 0.0;
        int stutterCount = 0;
        int activeWindows = 0;
        double cumulativeQualityCost = 0.0;
        int qualityLossWindows = 0;
        int incorrectInterventions = 0;

        boolean trackingRecovery = false;
        int currentRecoveryWindows = 0;
        int qualityRecoveryLatency = 0;
        long computeNanos = 0L;

        for (int i = 0; i < n; i++) {
            boolean allowed = scenario.permitted()[i];
            for (Action a : actions) {
                a.allowed = allowed;
            }

            if (policy == Policy.STATIC || policy == Policy.THRESHOLD) {
                long t0 = System.nanoTime();
                Action primary = actions.get(0);
                boolean withinBudget = primary.qualityCost <= profile.maxQualityBudget() + 1e-9;
                boolean want = primary.allowed && withinBudget && (policy == Policy.STATIC || scenario.baselineMs()[i] > 20.0);
                if (want && !primary.active) primary.apply();
                if (!want && primary.active) primary.rollback();
                computeNanos += System.nanoTime() - t0;
            }

            double activeEffect = 0.0;
            double activeTailMitigation = 0.0;
            double activeQualityCost = 0.0;
            boolean anyActive = false;
            boolean anyHarmfulActive = false;

            for (int aIdx = 0; aIdx < actions.size(); aIdx++) {
                Action a = actions.get(aIdx);
                if (!a.active) continue;
                anyActive = true;
                ActionSpec spec = scenario.actions().get(aIdx);
                double eff = spec.effectMs()[i];
                activeEffect += eff;
                activeTailMitigation = Math.min(0.85, activeTailMitigation + spec.tailMitigationFraction());
                activeQualityCost += a.qualityCost;
                if (eff < 0.0) anyHarmfulActive = true;
            }

            if (anyActive) {
                activeWindows++;
                cumulativeQualityCost += activeQualityCost;
                qualityLossWindows++;
                if (anyHarmfulActive || scenario.baselineMs()[i] <= TARGET_MS) {
                    incorrectInterventions++;
                }
            }

            // Track quality-restoration latency when pressure drops below the recovery threshold.
            boolean inRelief = scenario.baselineMs()[i] < TARGET_MS * 0.88;
            if (inRelief && anyActive) {
                if (!trackingRecovery) {
                    trackingRecovery = true;
                    currentRecoveryWindows = 0;
                }
                currentRecoveryWindows++;
            } else if (trackingRecovery) {
                qualityRecoveryLatency = Math.max(qualityRecoveryLatency, currentRecoveryWindows);
                trackingRecovery = false;
                currentRecoveryWindows = 0;
            }

            // Simulate per-frame latencies within the 1s window.
            double windowFrameSum = 0.0;
            double spikeProb = scenario.tailSpikeProb()[i];
            double spikeMag = scenario.tailSpikeMs()[i] * (1.0 - activeTailMitigation);
            double sigma = scenario.noiseSigmaMs()[i];
            double base = scenario.baselineMs()[i];

            for (int f = 0; f < FRAMES_PER_WINDOW; f++) {
                double spike = random.nextDouble() < spikeProb ? spikeMag * (0.7 + 0.6 * random.nextDouble()) : 0.0;
                double noise = random.nextGaussian() * sigma;
                double frameMs = Math.max(0.5, base - activeEffect + spike + noise);
                allFrames[frameIdx++] = frameMs;
                frameSum += frameMs;
                windowFrameSum += frameMs;
                if (frameMs > STUTTER_THRESHOLD_MS) {
                    stutterCount++;
                }
                if (featurePolicy) {
                    long t0 = System.nanoTime();
                    pipeline.recordFrame(frameMs);
                    if (forecaster != null && !anyActive) {
                        forecaster.observe(frameMs);
                    }
                    computeNanos += System.nanoTime() - t0;
                }
            }

            double windowMeanMs = windowFrameSum / FRAMES_PER_WINDOW;
            if (policy == Policy.SIM_STATIONARY || policy == Policy.SIM_MOVEMENT || featurePolicy) {
                long end = (i + 1L) * SECOND;
                double weight = policy == Policy.SIM_STATIONARY
                        ? (scenario.motionWeight()[i] < 0.99 ? 0.0 : 1.0)
                        : scenario.motionWeight()[i];
                long t0 = System.nanoTime();
                if (featurePolicy) {
                    FeaturePipeline.MutableFeatures mf = pipeline.extractInto(
                            TARGET_MS,
                            scenario.particleRate()[i],
                            scenario.entityCount()[i],
                            scenario.blockEntityCount()[i],
                            Math.max(0.0, 1.0 - scenario.motionWeight()[i]),
                            0.45,
                            scenario.contaminated()[i] ? 1L : 0L,
                            scenario.shadersActive()[i],
                            scenario.contaminated()[i] ? 0.2 : 1.0,
                            featureBuffer
                    );
                    RegimeDetector.Status regimeStatus = regimeDetector.observe(mf.meanMs(), mf.madMs());
                    if (forecaster != null && regimeStatus.shiftDetected()) {
                        forecaster.notifyRegimeShift();
                    }
                    AdaptiveController.Window window;
                    if (policy == Policy.SIM_FORECAST) {
                        double predictedUntreatedMs = forecastUntreatedMs(forecaster);
                        window = AdaptiveController.Window.movementAware(
                                "synthetic",
                                windowMeanMs,
                                FRAMES_PER_WINDOW,
                                end - SECOND,
                                end,
                                weight,
                                scenario.contaminated()[i],
                                scenario.transition()[i],
                                false,
                                mf.p95Ms(),
                                mf.p99Ms(),
                                mf.stutterRate(),
                                predictedUntreatedMs
                        );
                    } else {
                        window = AdaptiveController.Window.movementAware(
                                "synthetic",
                                windowMeanMs,
                                FRAMES_PER_WINDOW,
                                end - SECOND,
                                end,
                                weight,
                                scenario.contaminated()[i],
                                scenario.transition()[i],
                                false
                        );
                    }
                    controller.tick(window, featureBuffer, end);
                } else {
                    AdaptiveController.Window window = AdaptiveController.Window.movementAware(
                            "synthetic",
                            windowMeanMs,
                            FRAMES_PER_WINDOW,
                            end - SECOND,
                            end,
                            weight,
                            scenario.contaminated()[i],
                            scenario.transition()[i],
                            false
                    );
                    controller.tick(window, end);
                }
                computeNanos += System.nanoTime() - t0;
            }
        }

        if (trackingRecovery) {
            qualityRecoveryLatency = Math.max(qualityRecoveryLatency, currentRecoveryWindows);
        }

        int learned = controller.snapshot().values().stream().mapToInt(AdaptiveController.Estimate::count).sum();
        controller.disable((n + 1L) * SECOND);
        for (Action a : actions) {
            if (a.active) a.rollback();
        }

        int totalSwitches = actions.stream().mapToInt(a -> a.switches).sum();
        int totalFailures = actions.stream().mapToInt(a -> a.failures).sum();

        Arrays.sort(allFrames);
        double meanMs = frameSum / allFrames.length;
        double p95Ms = percentile(allFrames, 0.95);
        double p99Ms = percentile(allFrames, 0.99);
        double computeMicrosPerTick = (computeNanos / 1000.0) / n;

        return new DetailedResult(
                policy,
                scenario.name(),
                meanMs,
                p95Ms,
                p99Ms,
                stutterCount,
                totalSwitches,
                activeWindows,
                cumulativeQualityCost,
                qualityLossWindows,
                qualityRecoveryLatency,
                incorrectInterventions,
                learned,
                totalFailures,
                computeMicrosPerTick
        );
    }

    private static List<Action> buildActionsForPolicy(ScenarioSpec scenario, Policy policy) {
        List<ActionSpec> specs = scenario.actions();
        if (policy == Policy.SIM_CONTEXTUAL || policy == Policy.SIM_FORECAST) {
            List<Action> list = new ArrayList<>(specs.size());
            for (ActionSpec s : specs) {
                list.add(new Action(s.id(), s.conflictGroup(), s.qualityCost(), s.switchingCost(), s.levelRank()));
            }
            return list;
        }
        // Single-action legacy policies (NONE, STATIC, THRESHOLD, SIM_STATIONARY, SIM_MOVEMENT) operate on the primary action.
        ActionSpec first = specs.get(0);
        return List.of(new Action(first.id(), first.conflictGroup(), first.qualityCost(), first.switchingCost(), first.levelRank()));
    }

    private static double percentile(double[] sorted, double q) {
        int idx = Math.min(sorted.length - 1, Math.max(0, (int) Math.floor(q * (sorted.length - 1))));
        return sorted[idx];
    }

    /**
     * Computes quality-adjusted net benefit relative to the {@link Policy#NONE} baseline using {@link QualityRewardModel}.
     */
    public static double qualityAdjustedScore(DetailedResult result, DetailedResult noneBaseline, int windows) {
        return qualityAdjustedScore(result, noneBaseline, windows, PerformanceProfile.BALANCED);
    }

    public static double qualityAdjustedScore(
            DetailedResult result, DetailedResult noneBaseline, int windows, PerformanceProfile profile) {
        int totalFrames = Math.max(1, windows * FRAMES_PER_WINDOW);
        double avgQualityCost = result.cumulativeQualityCost() / Math.max(1, windows);
        double avgSwitchCost = (result.switches() * 0.05) / Math.max(1, windows);
        return QualityRewardModel.evaluate(
                noneBaseline.meanMs(),
                result.meanMs(),
                noneBaseline.p95Ms(),
                result.p95Ms(),
                noneBaseline.p99Ms(),
                result.p99Ms(),
                (double) noneBaseline.stutterCount() / totalFrames,
                (double) result.stutterCount() / totalFrames,
                avgQualityCost,
                avgSwitchCost,
                profile
        );
    }

    // ==================== Development Scenarios ====================

    /**
     * Dev Scenario 1 (180s): baseline 15->26->15, effect +4 then -2, GC spike at 75, permission drop at 140, gentle motion.
     */
    public static ScenarioSpec steadyPressureWithContamination() {
        int n = 180;
        double[] base = new double[n], motion = new double[n], eff = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n];
        for (int i = 0; i < n; i++) {
            base[i] = (i < 30 || i >= 150) ? 15.0 : 26.0;
            eff[i] = i < 100 ? 4.0 : -2.0;
            dirty[i] = i == 75;
            allowed[i] = i != 140;
            motion[i] = (i % 5 == 0) ? 0.85 : 1.0;
            sigma[i] = 0.12;
            pRate[i] = 90.0;
            eCount[i] = 80;
        }
        return new ScenarioSpec("SteadyPressureWithContamination", false, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount,
                List.of(new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, eff, 0.15)));
    }

    /**
     * Dev Scenario 2 (200s): dual particle + entity pressure with 3 compatible action groups
     * (`particles`, `entity_distance`, `texture_animations`), exercising MultiActionArbiter stacking within quality budget.
     */
    public static ScenarioSpec multiActionBurstLoad() {
        int n = 200;
        double[] base = new double[n], motion = new double[n];
        double[] effParticles = new double[n], effEntity = new double[n], effTex = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean burst = i >= 20 && i < 165;
            base[i] = burst ? 29.0 : 14.0;
            effParticles[i] = burst ? 3.8 : 1.0;
            effEntity[i] = burst ? 4.2 : 1.0;
            effTex[i] = burst ? 2.5 : 0.8;
            motion[i] = (i % 6 == 0) ? 0.88 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.15;
            pRate[i] = burst ? 180.0 : 30.0;
            eCount[i] = burst ? 210 : 40;
            spikeProb[i] = burst ? 0.03 : 0.0;
            spikeMs[i] = burst ? 10.0 : 0.0;
        }
        return new ScenarioSpec("MultiActionBurstLoad", false, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount,
                List.of(
                        new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, effParticles, 0.25),
                        new ActionSpec("entity_distance", "entity_distance", 0.30, 0.05, 1, effEntity, 0.20),
                        new ActionSpec("texture_animations", "texture_animations", 0.15, 0.04, 1, effTex, 0.10)
                ));
    }

    /**
     * Dev Scenario 3 (180s): active camera movement, periodic teleports, Gaussian + heavy-tail noise.
     */
    public static ScenarioSpec oscillatingMotionAndNoise() {
        int n = 180;
        double[] base = new double[n], motion = new double[n], eff = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n];
        for (int i = 0; i < n; i++) {
            base[i] = (i >= 20 && i < 155) ? 25.0 : 14.5;
            eff[i] = 4.2;
            boolean teleport = (i > 0 && i % 45 == 0);
            trans[i] = teleport;
            dirty[i] = teleport;
            motion[i] = teleport ? 0.0 : 0.55 + 0.45 * Math.abs(Math.sin(i * 0.25));
            allowed[i] = true;
            sigma[i] = 0.35;
            spikeProb[i] = 0.04;
            spikeMs[i] = 14.0;
            pRate[i] = 110.0;
            eCount[i] = 100;
        }
        return new ScenarioSpec("OscillatingMotionAndNoise", false, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount,
                List.of(new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, eff, 0.25)));
    }

    // ==================== Held-Out Evaluation Scenarios ====================

    /**
     * Held-Out Scenario 4 (200s): action effect reverses from +5ms to -3ms mid-run,
     * testing sustained regression detection and learning adaptation.
     */
    public static ScenarioSpec nonStationaryEffectReversal() {
        int n = 200;
        double[] base = new double[n], motion = new double[n], eff = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n];
        for (int i = 0; i < n; i++) {
            base[i] = (i >= 15 && i < 185) ? 25.0 : 14.0;
            eff[i] = i < 100 ? 5.0 : -3.0;
            motion[i] = (i % 7 == 0) ? 0.90 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.12;
            pRate[i] = 100.0;
            eCount[i] = 95;
        }
        return new ScenarioSpec("NonStationaryEffectReversal", true, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount,
                List.of(new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, eff, 0.20)));
    }

    /**
     * Held-Out Scenario 5 (180s): moderate mean ~19ms with frequent P95/P99 stutters up to 45ms.
     */
    public static ScenarioSpec tailStutterWorkload() {
        int n = 180;
        double[] base = new double[n], motion = new double[n], eff = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean activePhase = i >= 20 && i < 160;
            base[i] = activePhase ? 17.6 : 14.0;
            eff[i] = activePhase ? 2.4 : 0.5;
            spikeProb[i] = activePhase ? 0.06 : 0.0;
            spikeMs[i] = activePhase ? 27.0 : 0.0; // 17.6 + 27.0 ~= 44.6ms P95/P99 stutters
            motion[i] = (i % 8 == 0) ? 0.85 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.15;
            pRate[i] = 130.0;
            eCount[i] = 120;
        }
        return new ScenarioSpec("TailStutterWorkload", true, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount,
                List.of(new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, eff, 0.65)));
    }

    /**
     * Held-Out Scenario 6 (180s): cold start -> 60s pressure -> 60s relief -> 30s second pressure wave,
     * measuring quality-restoration latency and re-engagement.
     */
    public static ScenarioSpec coldStartAndRecovery() {
        int n = 180;
        double[] base = new double[n], motion = new double[n], eff = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean pressure = (i >= 30 && i < 90) || (i >= 150);
            base[i] = pressure ? 26.0 : 13.5;
            eff[i] = pressure ? 5.0 : 1.0;
            motion[i] = (i % 6 == 0) ? 0.88 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.12;
            pRate[i] = pressure ? 140.0 : 35.0;
            eCount[i] = pressure ? 140 : 35;
        }
        return new ScenarioSpec("ColdStartAndRecovery", true, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount,
                List.of(new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, eff, 0.25)));
    }

    /**
     * Dev Scenario: ordinary gameplay mostly within 16.67ms target with two brief mild bumps,
     * testing false-positive suppression and minimal quality cost.
     */
    public static ScenarioSpec ordinaryGameplay() {
        int n = 180;
        double[] base = new double[n], motion = new double[n], effParticles = new double[n], effClouds = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n], beCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n], shaders = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean mildBump = (i >= 50 && i < 56) || (i >= 120 && i < 126);
            base[i] = mildBump ? 18.2 : 13.8;
            effParticles[i] = 2.5;
            effClouds[i] = 1.2;
            motion[i] = (i % 5 == 0) ? 0.85 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.12;
            spikeProb[i] = 0.005;
            spikeMs[i] = 6.0;
            pRate[i] = 40.0;
            eCount[i] = 45;
            beCount[i] = 16;
        }
        return new ScenarioSpec("OrdinaryGameplay", false, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount, beCount, shaders,
                List.of(
                        new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, effParticles, 0.20),
                        new ActionSpec("cloud_distance", "clouds", 0.15, 0.04, 1, effClouds, 0.10)
                ));
    }

    /**
     * Dev Scenario: entity-heavy crowd workload with 3 compatible action groups.
     */
    public static ScenarioSpec entityHeavyCrowd() {
        int n = 180;
        double[] base = new double[n], motion = new double[n];
        double[] effEntity = new double[n], effShadows = new double[n], effParticles = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n], beCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n], shaders = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean crowd = i >= 20 && i < 155;
            base[i] = crowd ? 27.5 : 14.0;
            effEntity[i] = crowd ? 4.5 : 1.0;
            effShadows[i] = crowd ? 2.8 : 0.6;
            effParticles[i] = crowd ? 2.2 : 0.5;
            motion[i] = (i % 6 == 0) ? 0.88 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.15;
            spikeProb[i] = crowd ? 0.03 : 0.0;
            spikeMs[i] = crowd ? 11.0 : 0.0;
            pRate[i] = crowd ? 75.0 : 30.0;
            eCount[i] = crowd ? 280 : 40;
            beCount[i] = 24;
        }
        return new ScenarioSpec("EntityHeavyCrowd", false, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount, beCount, shaders,
                List.of(
                        new ActionSpec("entity_distance", "entity_distance", 0.30, 0.05, 1, effEntity, 0.25),
                        new ActionSpec("entity_shadows", "entity_shadows", 0.20, 0.04, 1, effShadows, 0.20),
                        new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, effParticles, 0.15)
                ));
    }

    /**
     * Held-Out Scenario: block-entity pressure (e.g. dense storage/redstone) with 3 compatible actions.
     */
    public static ScenarioSpec blockEntityPressure() {
        int n = 180;
        double[] base = new double[n], motion = new double[n];
        double[] effBe = new double[n], effSec = new double[n], effAmb = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n], beCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n], shaders = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean heavy = i >= 25 && i < 155;
            base[i] = heavy ? 26.5 : 14.0;
            effBe[i] = heavy ? 4.2 : 0.8;
            effSec[i] = heavy ? 3.6 : 0.8;
            effAmb[i] = heavy ? 1.8 : 0.4;
            motion[i] = (i % 7 == 0) ? 0.86 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.14;
            spikeProb[i] = heavy ? 0.025 : 0.0;
            spikeMs[i] = heavy ? 10.0 : 0.0;
            pRate[i] = 50.0;
            eCount[i] = 60;
            beCount[i] = heavy ? 220 : 20;
        }
        return new ScenarioSpec("BlockEntityPressure", true, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount, beCount, shaders,
                List.of(
                        new ActionSpec("block_entity_distance", "block_entities", 0.25, 0.05, 1, effBe, 0.25),
                        new ActionSpec("section_distance", "sections", 0.35, 0.06, 1, effSec, 0.20),
                        new ActionSpec("ambient_ticks", "ambient", 0.15, 0.04, 1, effAmb, 0.10)
                ));
    }

    /**
     * Held-Out Scenario: shader-enabled workload with elevated GPU/CPU frame times and tail spikes.
     */
    public static ScenarioSpec shaderWorkload() {
        int n = 180;
        double[] base = new double[n], motion = new double[n];
        double[] effClouds = new double[n], effShadows = new double[n], effParticles = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n], beCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n], shaders = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean heavy = i >= 20 && i < 155;
            base[i] = heavy ? 28.0 : 15.0;
            effClouds[i] = heavy ? 2.4 : 0.6;
            effShadows[i] = heavy ? 3.2 : 0.8;
            effParticles[i] = heavy ? 3.5 : 0.8;
            motion[i] = (i % 6 == 0) ? 0.85 : 1.0;
            allowed[i] = true;
            shaders[i] = true;
            sigma[i] = 0.16;
            spikeProb[i] = heavy ? 0.04 : 0.0;
            spikeMs[i] = heavy ? 14.0 : 0.0;
            pRate[i] = heavy ? 120.0 : 45.0;
            eCount[i] = heavy ? 130 : 50;
            beCount[i] = 36;
        }
        return new ScenarioSpec("ShaderWorkload", true, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount, beCount, shaders,
                List.of(
                        new ActionSpec("cloud_distance", "clouds", 0.15, 0.04, 1, effClouds, 0.15),
                        new ActionSpec("entity_shadows", "entity_shadows", 0.20, 0.04, 1, effShadows, 0.25),
                        new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, effParticles, 0.30)
                ));
    }

    /**
     * Held-Out Scenario: abrupt step-wise regime changes testing RegimeDetector and FrameForecaster adaptation.
     */
    public static ScenarioSpec suddenRegimeChange() {
        int n = 200;
        double[] base = new double[n], motion = new double[n], effParticles = new double[n], effEntity = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n], beCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n], shaders = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean high = (i >= 40 && i < 110) || (i >= 150);
            base[i] = high ? (i >= 150 ? 28.5 : 30.5) : 14.2;
            effParticles[i] = high ? 4.4 : 0.8;
            effEntity[i] = high ? 3.8 : 0.7;
            trans[i] = (i == 40 || i == 110 || i == 150);
            motion[i] = (i % 8 == 0) ? 0.88 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.14;
            spikeProb[i] = high ? 0.03 : 0.0;
            spikeMs[i] = high ? 12.0 : 0.0;
            pRate[i] = high ? 150.0 : 40.0;
            eCount[i] = high ? 160 : 45;
            beCount[i] = 24;
        }
        return new ScenarioSpec("SuddenRegimeChange", true, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount, beCount, shaders,
                List.of(
                        new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, effParticles, 0.25),
                        new ActionSpec("entity_distance", "entity_distance", 0.30, 0.05, 1, effEntity, 0.20)
                ));
    }

    /**
     * Held-Out Scenario (360s): long-running multi-wave pressure, relief, and tail stutters
     * testing sustained learning, quality restoration, and re-engagement.
     */
    public static ScenarioSpec longRunningLearning() {
        int n = 360;
        double[] base = new double[n], motion = new double[n], effParticles = new double[n], effEntity = new double[n];
        double[] spikeProb = new double[n], spikeMs = new double[n], sigma = new double[n], pRate = new double[n];
        int[] eCount = new int[n], beCount = new int[n];
        boolean[] dirty = new boolean[n], trans = new boolean[n], allowed = new boolean[n], shaders = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean wave = (i >= 30 && i < 110) || (i >= 150 && i < 230) || (i >= 270 && i < 330);
            base[i] = wave ? 25.5 : 13.6;
            effParticles[i] = wave ? 4.2 : 0.9;
            effEntity[i] = wave ? 3.5 : 0.7;
            motion[i] = (i % 6 == 0) ? 0.87 : 1.0;
            allowed[i] = true;
            sigma[i] = 0.14;
            spikeProb[i] = wave ? 0.04 : 0.0;
            spikeMs[i] = wave ? 18.0 : 0.0;
            pRate[i] = wave ? 145.0 : 35.0;
            eCount[i] = wave ? 150 : 40;
            beCount[i] = 28;
        }
        return new ScenarioSpec("LongRunningLearning", true, n, base, motion, dirty, trans, allowed,
                spikeProb, spikeMs, sigma, pRate, eCount, beCount, shaders,
                List.of(
                        new ActionSpec("particles_budget", "particles", 0.25, 0.05, 1, effParticles, 0.45),
                        new ActionSpec("entity_distance", "entity_distance", 0.30, 0.05, 1, effEntity, 0.25)
                ));
    }

    public static List<ScenarioSpec> allScenarios() {
        return List.of(
                // 5 Dev scenarios
                ordinaryGameplay(),
                multiActionBurstLoad(),
                entityHeavyCrowd(),
                steadyPressureWithContamination(),
                oscillatingMotionAndNoise(),
                // 5 Held-out scenarios
                blockEntityPressure(),
                shaderWorkload(),
                suddenRegimeChange(),
                nonStationaryEffectReversal(),
                longRunningLearning()
        );
    }

    /**
     * Evaluates STATIC, THRESHOLD, SIM_MOVEMENT, SIM_CONTEXTUAL, and SIM_FORECAST across matched quality budgets
     * ({@link PerformanceProfile#BALANCED}, {@link PerformanceProfile#PERFORMANCE}, {@link PerformanceProfile#AGGRESSIVE}).
     */
    public static List<FrontierPoint> qualityMatchedFrontier(List<ScenarioSpec> scenarios, long[] seeds) {
        PerformanceProfile[] budgets = {
                PerformanceProfile.BALANCED,
                PerformanceProfile.PERFORMANCE,
                PerformanceProfile.AGGRESSIVE
        };
        Policy[] frontierPolicies = {
                Policy.STATIC,
                Policy.THRESHOLD,
                Policy.SIM_MOVEMENT,
                Policy.SIM_CONTEXTUAL,
                Policy.SIM_FORECAST
        };
        List<FrontierPoint> points = new ArrayList<>();
        int count = Math.max(1, scenarios.size());

        for (PerformanceProfile budgetProfile : budgets) {
            Map<Policy, Double> meanGainSum = new LinkedHashMap<>();
            Map<Policy, Double> p95GainSum = new LinkedHashMap<>();
            Map<Policy, Double> stutterRedSum = new LinkedHashMap<>();
            Map<Policy, Double> qCostSum = new LinkedHashMap<>();
            Map<Policy, Double> qScoreSum = new LinkedHashMap<>();
            Map<Policy, Integer> badIntSum = new LinkedHashMap<>();
            for (Policy p : frontierPolicies) {
                meanGainSum.put(p, 0.0);
                p95GainSum.put(p, 0.0);
                stutterRedSum.put(p, 0.0);
                qCostSum.put(p, 0.0);
                qScoreSum.put(p, 0.0);
                badIntSum.put(p, 0);
            }

            for (ScenarioSpec scenario : scenarios) {
                List<DetailedResult> noneResults = new ArrayList<>(seeds.length);
                for (long s : seeds) {
                    noneResults.add(evaluateScenario(scenario, Policy.NONE, budgetProfile, s));
                }
                double noneMean = noneResults.stream().mapToDouble(DetailedResult::meanMs).average().orElse(0.0);
                double noneP95 = noneResults.stream().mapToDouble(DetailedResult::p95Ms).average().orElse(0.0);
                double noneStutter = noneResults.stream().mapToInt(DetailedResult::stutterCount).average().orElse(0.0);

                for (Policy p : frontierPolicies) {
                    List<DetailedResult> rs = new ArrayList<>(seeds.length);
                    double qs = 0.0;
                    for (int k = 0; k < seeds.length; k++) {
                        DetailedResult r = evaluateScenario(scenario, p, budgetProfile, seeds[k]);
                        rs.add(r);
                        qs += qualityAdjustedScore(r, noneResults.get(k), scenario.windows(), budgetProfile);
                    }
                    double mean = rs.stream().mapToDouble(DetailedResult::meanMs).average().orElse(0.0);
                    double p95 = rs.stream().mapToDouble(DetailedResult::p95Ms).average().orElse(0.0);
                    double stutter = rs.stream().mapToInt(DetailedResult::stutterCount).average().orElse(0.0);
                    double qCost = rs.stream().mapToDouble(DetailedResult::cumulativeQualityCost).average().orElse(0.0);
                    int bad = (int) Math.round(rs.stream().mapToInt(DetailedResult::incorrectInterventions).average().orElse(0.0));

                    meanGainSum.merge(p, noneMean - mean, Double::sum);
                    p95GainSum.merge(p, noneP95 - p95, Double::sum);
                    double stutterPct = noneStutter > 0.0 ? ((noneStutter - stutter) / noneStutter) * 100.0 : 0.0;
                    stutterRedSum.merge(p, stutterPct, Double::sum);
                    qCostSum.merge(p, qCost, Double::sum);
                    qScoreSum.merge(p, qs / seeds.length, Double::sum);
                    badIntSum.merge(p, bad, Integer::sum);
                }
            }

            for (Policy p : frontierPolicies) {
                double totalGain = meanGainSum.get(p);
                double totalQCost = qCostSum.get(p);
                double gainPerQ = totalQCost > 0.0 ? totalGain / totalQCost : 0.0;
                points.add(new FrontierPoint(
                        budgetProfile,
                        budgetProfile.maxQualityBudget(),
                        p,
                        totalGain / count,
                        p95GainSum.get(p) / count,
                        stutterRedSum.get(p) / count,
                        totalQCost,
                        gainPerQ,
                        qScoreSum.get(p) / count,
                        badIntSum.get(p)
                ));
            }
        }
        return points;
    }

    public static void main(String[] args) {
        long[] seeds = {17L, 42L, 99L};
        List<ScenarioSpec> scenarios = allScenarios();
        System.out.println("CAIE Offline Trace-Replay Laboratory 3.0 (synthetic 1s windows, 60 frames/window, seeds: 17, 42, 99)");
        System.out.println("SIM policies are experimental variants of the current controller, not historical implementations.");
        System.out.println("SIM_FORECAST uses a forecast counterfactual and does not represent the crashfix runtime policy.");
        System.out.println("Synthetic results are not Minecraft FPS measurements.");
        System.out.println("=".repeat(124));

        Map<Policy, Double> aggMean = new LinkedHashMap<>();
        Map<Policy, Double> aggP95 = new LinkedHashMap<>();
        Map<Policy, Double> aggP99 = new LinkedHashMap<>();
        Map<Policy, Integer> aggStutters = new LinkedHashMap<>();
        Map<Policy, Integer> aggSwitches = new LinkedHashMap<>();
        Map<Policy, Double> aggQCost = new LinkedHashMap<>();
        Map<Policy, Double> aggScore = new LinkedHashMap<>();
        Map<Policy, Integer> aggIncorrect = new LinkedHashMap<>();
        Map<Policy, Integer> aggRecovery = new LinkedHashMap<>();
        Map<Policy, Double> aggUsPerTick = new LinkedHashMap<>();
        for (Policy p : Policy.values()) {
            aggMean.put(p, 0.0);
            aggP95.put(p, 0.0);
            aggP99.put(p, 0.0);
            aggStutters.put(p, 0);
            aggSwitches.put(p, 0);
            aggQCost.put(p, 0.0);
            aggScore.put(p, 0.0);
            aggIncorrect.put(p, 0);
            aggRecovery.put(p, 0);
            aggUsPerTick.put(p, 0.0);
        }

        for (ScenarioSpec scenario : scenarios) {
            System.out.printf(Locale.ROOT, "%n[%s] %s (%ds)%n",
                    scenario.heldOut() ? "HELD-OUT" : "DEV", scenario.name(), scenario.windows());
            System.out.println("Policy      meanMs   p95Ms   p99Ms  stutter  switch  active   qCost  qLossWin  recLat  badInt  learned   us/tick   qScore");

            Map<Policy, List<DetailedResult>> byPolicy = new LinkedHashMap<>();
            for (Policy p : Policy.values()) {
                List<DetailedResult> list = new ArrayList<>(seeds.length);
                for (long s : seeds) {
                    list.add(evaluateScenario(scenario, p, s));
                }
                byPolicy.put(p, list);
            }
            List<DetailedResult> noneResults = byPolicy.get(Policy.NONE);

            for (Policy p : Policy.values()) {
                List<DetailedResult> rs = byPolicy.get(p);
                double mean = rs.stream().mapToDouble(DetailedResult::meanMs).average().orElse(0.0);
                double p95 = rs.stream().mapToDouble(DetailedResult::p95Ms).average().orElse(0.0);
                double p99 = rs.stream().mapToDouble(DetailedResult::p99Ms).average().orElse(0.0);
                int stutter = (int) Math.round(rs.stream().mapToInt(DetailedResult::stutterCount).average().orElse(0.0));
                int sw = (int) Math.round(rs.stream().mapToInt(DetailedResult::switches).average().orElse(0.0));
                int act = (int) Math.round(rs.stream().mapToInt(DetailedResult::activeWindows).average().orElse(0.0));
                double qCost = rs.stream().mapToDouble(DetailedResult::cumulativeQualityCost).average().orElse(0.0);
                int qLoss = (int) Math.round(rs.stream().mapToInt(DetailedResult::qualityLossWindows).average().orElse(0.0));
                int rec = (int) Math.round(rs.stream().mapToInt(DetailedResult::qualityRecoveryLatency).average().orElse(0.0));
                int bad = (int) Math.round(rs.stream().mapToInt(DetailedResult::incorrectInterventions).average().orElse(0.0));
                int lrn = (int) Math.round(rs.stream().mapToInt(DetailedResult::learned).average().orElse(0.0));
                double us = rs.stream().mapToDouble(DetailedResult::computeMicrosPerTick).average().orElse(0.0);

                double qScoreSum = 0.0;
                for (int k = 0; k < seeds.length; k++) {
                    qScoreSum += qualityAdjustedScore(rs.get(k), noneResults.get(k), scenario.windows());
                }
                double qScore = qScoreSum / seeds.length;

                aggMean.merge(p, mean, Double::sum);
                aggP95.merge(p, p95, Double::sum);
                aggP99.merge(p, p99, Double::sum);
                aggStutters.merge(p, stutter, Integer::sum);
                aggSwitches.merge(p, sw, Integer::sum);
                aggQCost.merge(p, qCost, Double::sum);
                aggScore.merge(p, qScore, Double::sum);
                aggIncorrect.merge(p, bad, Integer::sum);
                aggRecovery.merge(p, rec, Integer::sum);
                aggUsPerTick.merge(p, us, Double::sum);

                System.out.printf(Locale.ROOT,
                        "%-10s %7.3f %7.3f %7.3f %8d %7d %7d %7.2f %9d %7d %7d %8d %9.2f %8.3f%n",
                        p, mean, p95, p99, stutter, sw, act, qCost, qLoss, rec, bad, lrn, us, qScore);
            }
        }

        int count = scenarios.size();
        System.out.println("\n" + "=".repeat(124));
        System.out.printf(Locale.ROOT, "AGGREGATE SUMMARY ACROSS ALL %d SCENARIOS (mean/sum over scenarios & 3 seeds)%n", count);
        System.out.println("Policy      meanMs   p95Ms   p99Ms  totStut  totSw  totalQCost  sumRecLat  totBadInt   us/tick  meanQScore");
        for (Policy p : Policy.values()) {
            System.out.printf(Locale.ROOT, "%-10s %7.3f %7.3f %7.3f %8d %6d %11.2f %10d %10d %9.2f %11.3f%n",
                    p, aggMean.get(p) / count, aggP95.get(p) / count, aggP99.get(p) / count,
                    aggStutters.get(p), aggSwitches.get(p),
                    aggQCost.get(p), aggRecovery.get(p), aggIncorrect.get(p),
                    aggUsPerTick.get(p) / count, aggScore.get(p) / count);
        }

        System.out.println("\n" + "=".repeat(124));
        System.out.println("QUALITY-MATCHED FRONTIER COMPARISON (STATIC vs THRESHOLD vs SIM_MOVEMENT vs SIM_CONTEXTUAL vs SIM_FORECAST)");
        System.out.println("Profile       qBudget  Policy      meanGainMs  p95GainMs  stutRed%  totalQCost  gain/qUnit  badInt  meanQScore");
        for (FrontierPoint fp : qualityMatchedFrontier(scenarios, seeds)) {
            System.out.printf(Locale.ROOT,
                    "%-12s %7.2f  %-10s %10.3f %9.3f %8.2f%% %11.2f %11.4f %7d %11.3f%n",
                    fp.profile(), fp.qualityBudget(), fp.policy(),
                    fp.avgMeanGainMs(), fp.avgP95GainMs(), fp.avgStutterReductionPct(),
                    fp.totalQualityCost(), fp.gainPerQualityUnit(),
                    fp.totalBadInterventions(), fp.meanQScore());
        }
    }
}
