package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.compatibility.ModCompatibility;
import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

final class Caie2EngineTest {

    @TempDir
    Path tempDir;

    // --- QualityRewardModel ---

    @Test
    void qualityRewardModelRewardsMeanTailAndStutterImprovement() {
        double reward = QualityRewardModel.evaluate(
                24.0, 16.0,
                32.0, 18.0,
                45.0, 20.0,
                0.15, 0.02,
                0.0, 0.0,
                PerformanceProfile.BALANCED
        );
        assertTrue(reward > 10.0, "Expected strong positive reward, got " + reward);

        double noImprovement = QualityRewardModel.evaluate(20.0, 20.0, 0.0, 0.0, 0.4, 1.25);
        assertEquals(0.0, noImprovement, 1e-9);
    }

    @Test
    void qualityRewardModelPenalizesQualityAndSwitchingCostsByProfile() {
        double conservative = QualityRewardModel.evaluate(
                20.0, 18.0, 22.0, 20.0, 25.0, 22.0, 0.0, 0.0,
                0.5, 0.1, PerformanceProfile.CONSERVATIVE);
        double aggressive = QualityRewardModel.evaluate(
                20.0, 18.0, 22.0, 20.0, 25.0, 22.0, 0.0, 0.0,
                0.5, 0.1, PerformanceProfile.AGGRESSIVE);

        assertTrue(aggressive > conservative);
        assertEquals(2.00, QualityRewardModel.qualityWeightFor(PerformanceProfile.CONSERVATIVE), 1e-9);
        assertEquals(0.65, QualityRewardModel.qualityWeightFor(PerformanceProfile.AGGRESSIVE), 1e-9);
    }

    @Test
    void qualityRewardModelHandlesNanAndInfiniteInputsSafely() {
        assertEquals(0.0, QualityRewardModel.evaluate(Double.NaN, 16.0, 0.2, 0.05, 0.4, 1.25));
        assertEquals(0.0, QualityRewardModel.evaluate(16.0, Double.POSITIVE_INFINITY, 0.2, 0.05, 0.4, 1.25));

        double partialNan = QualityRewardModel.evaluate(
                20.0, 15.0,
                Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NaN,
                Double.NaN, Double.NaN,
                Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN
        );
        assertTrue(Double.isFinite(partialNan));
        assertEquals(5.0, partialNan, 1e-9);
    }

    // --- ContextualBanditPolicy ---

    @Test
    void contextualBanditLearnsFeatureSpecificActionPreferences() {
        ContextualBanditPolicy policy = new ContextualBanditPolicy();
        double[] particleFeatures = {0.8, 0.5, 0.3, 0.95, 0.1, 0.1, 0.3, 0.0};
        double[] entityFeatures = {0.8, 0.5, 0.3, 0.05, 0.95, 0.1, 0.3, 0.0};

        for (int i = 0; i < 15; i++) {
            policy.recordOutcome("overworld", "particles_low", 6.0, particleFeatures);
            policy.recordOutcome("overworld", "entities_low", -1.0, particleFeatures);
            policy.recordOutcome("overworld", "particles_low", -1.0, entityFeatures);
            policy.recordOutcome("overworld", "entities_low", 6.0, entityFeatures);
        }

        var candParticle = new ContextualBanditPolicy.ActionCandidate("particles_low", 0.2, 0.05, true);
        var candEntity = new ContextualBanditPolicy.ActionCandidate("entities_low", 0.2, 0.05, true);

        double pInParticleCtx = policy.scoreNetUtility("overworld", candParticle, particleFeatures, 0.25, 1.0, true);
        double eInParticleCtx = policy.scoreNetUtility("overworld", candEntity, particleFeatures, 0.25, 1.0, true);
        assertTrue(pInParticleCtx > eInParticleCtx, "Expected particle action preferred in particle context");

        double pInEntityCtx = policy.scoreNetUtility("overworld", candParticle, entityFeatures, 0.25, 1.0, true);
        double eInEntityCtx = policy.scoreNetUtility("overworld", candEntity, entityFeatures, 0.25, 1.0, true);
        assertTrue(eInEntityCtx > pInEntityCtx, "Expected entity action preferred in entity context");
    }

    @Test
    void contextualBanditForgetsStaleRewardsOnReversal() {
        ContextualBanditPolicy policy = new ContextualBanditPolicy();
        double[] features = {0.5, 0.3, 0.2, 0.4, 0.2, 0.1, 0.4, 0.0};
        var candidate = new ContextualBanditPolicy.ActionCandidate("action_a", 0.1, 0.02, true);

        for (int i = 0; i < 20; i++) {
            policy.recordOutcome("ctx", "action_a", 5.0, features);
        }
        double positiveUtility = policy.scoreNetUtility("ctx", candidate, features, 0.25, 1.0, false);
        assertTrue(positiveUtility > 0.0);

        for (int i = 0; i < 40; i++) {
            policy.recordOutcome("ctx", "action_a", -5.0, features);
        }
        double reversedUtility = policy.scoreNetUtility("ctx", candidate, features, 0.25, 1.0, false);
        assertTrue(reversedUtility < 0.0, "Expected discounted forgetting to flip utility negative, got " + reversedUtility);
    }

    @Test
    void contextualBanditRemainsFiniteOnExtremeAndNanFeatures() {
        ContextualBanditPolicy policy = new ContextualBanditPolicy();
        double[] nanFeatures = {Double.NaN, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5};
        double[] extremeFeatures = {1e300, -1e300, 999.0, -50.0, 0.5, 0.5, 0.5, 0.5};

        policy.recordOutcome("ctx", "a", Double.NaN, extremeFeatures);
        policy.recordOutcome("ctx", "a", 4.0, nanFeatures);
        for (int i = 0; i < 10; i++) {
            policy.recordOutcome("ctx", "a", 4.0, extremeFeatures);
        }

        var cand = new ContextualBanditPolicy.ActionCandidate("a", 0.1, 0.02, true);
        double u1 = policy.scoreNetUtility("ctx", cand, extremeFeatures, 0.25, 1.0, true);
        double u2 = policy.scoreNetUtility("ctx", cand, nanFeatures, 0.25, 1.0, true);
        assertTrue(Double.isFinite(u1));
        assertTrue(Double.isFinite(u2));
    }

    @Test
    void contextualBanditScoreNetUtilityMatchesScoreRecord() {
        ContextualBanditPolicy policy = new ContextualBanditPolicy();
        for (int i = 0; i < 5; i++) {
            policy.recordOutcome("nether", "clouds", 2.5);
        }
        var cand = new ContextualBanditPolicy.ActionCandidate("clouds", 0.15, 0.02, true);

        var full = policy.score("nether", cand, 0.25, 0.80, true);
        double fast = policy.scoreNetUtility("nether", cand, null, 0.25, 0.80, true);
        assertEquals(full.netUtility(), fast, 1e-12);

        var blocked = new ContextualBanditPolicy.ActionCandidate("clouds", 0.90, 0.02, true);
        assertEquals(Double.NEGATIVE_INFINITY, policy.scoreNetUtility("nether", blocked, null, 0.25, 0.80, true));

        var snapshot = policy.snapshot();
        policy.clear();
        assertTrue(policy.snapshot().isEmpty());
        policy.restore(snapshot);
        assertEquals(1, policy.snapshot().size());
    }

    // --- MultiActionArbiter ---

    private static final class StubAction implements AdaptiveController.Action {
        private final String id;
        private final String group;
        private final int rank;
        private final double qualityCost;
        boolean permitted = true;
        boolean applyResult = true;
        boolean throwOnApply = false;
        int applies;
        int rollbacks;

        StubAction(String id, String group, int rank, double qualityCost) {
            this.id = id;
            this.group = group;
            this.rank = rank;
            this.qualityCost = qualityCost;
        }

        @Override public String id() { return id; }
        @Override public String conflictGroup() { return group; }
        @Override public int levelRank() { return rank; }
        @Override public double qualityCost() { return qualityCost; }
        @Override public boolean permitted() { return permitted; }

        @Override
        public boolean apply() {
            if (throwOnApply) {
                throw new IllegalStateException("apply error");
            }
            if (!applyResult) {
                return false;
            }
            applies++;
            return true;
        }

        @Override
        public void rollback() {
            rollbacks++;
        }
    }

    @Test
    void arbiterEnforcesConflictGroupExclusivity() {
        MultiActionArbiter arbiter = new MultiActionArbiter();
        StubAction low = new StubAction("p_low", "particles", 1, 0.15);
        StubAction min = new StubAction("p_min", "particles", 2, 0.30);
        arbiter.register(new MultiActionArbiter.Descriptor(low.id(), low.conflictGroup(), low.levelRank(), low.qualityCost(), low));
        arbiter.register(new MultiActionArbiter.Descriptor(min.id(), min.conflictGroup(), min.levelRank(), min.qualityCost(), min));

        assertTrue(arbiter.beginTrial("p_low", 1.0));
        arbiter.retainTrial();
        assertTrue(arbiter.isGroupActive("particles"));
        assertFalse(arbiter.canTrial("p_min", 1.0));
        assertFalse(arbiter.beginTrial("p_min", 1.0));
    }

    @Test
    void arbiterStacksDistinctGroupsWithinBudgetAndRejectsOverBudget() {
        MultiActionArbiter arbiter = new MultiActionArbiter();
        StubAction a = new StubAction("a", "group_a", 1, 0.25);
        StubAction b = new StubAction("b", "group_b", 1, 0.20);
        StubAction c = new StubAction("c", "group_c", 1, 0.10);
        arbiter.register(new MultiActionArbiter.Descriptor(a.id(), a.conflictGroup(), 1, 0.25, a));
        arbiter.register(new MultiActionArbiter.Descriptor(b.id(), b.conflictGroup(), 1, 0.20, b));
        arbiter.register(new MultiActionArbiter.Descriptor(c.id(), c.conflictGroup(), 1, 0.10, c));

        // With CAIE 3.0 diminishing-returns stacking penalty (1.2x), 0.25 + 0.20 * 1.2 = 0.49 <= 0.50
        assertTrue(arbiter.beginTrial("a", 0.50));
        arbiter.retainTrial();
        assertTrue(arbiter.beginTrial("b", 0.50));
        arbiter.retainTrial();
        assertEquals(0.45, arbiter.activeQualityBudgetUsed(), 1e-9);

        assertFalse(arbiter.canTrial("c", 0.50));
        assertFalse(arbiter.beginTrial("c", 0.50));
    }

    @Test
    void arbiterSelectsHighestQualityCostActiveAndRollsBackSingleGroup() {
        MultiActionArbiter arbiter = new MultiActionArbiter();
        StubAction a = new StubAction("a", "group_a", 1, 0.20);
        StubAction b = new StubAction("b", "group_b", 2, 0.40);
        StubAction c = new StubAction("c", "group_c", 1, 0.40);
        arbiter.register(new MultiActionArbiter.Descriptor(a.id(), a.conflictGroup(), a.levelRank(), a.qualityCost(), a));
        arbiter.register(new MultiActionArbiter.Descriptor(b.id(), b.conflictGroup(), b.levelRank(), b.qualityCost(), b));
        arbiter.register(new MultiActionArbiter.Descriptor(c.id(), c.conflictGroup(), c.levelRank(), c.qualityCost(), c));

        arbiter.beginTrial("a", 1.5);
        arbiter.retainTrial();
        arbiter.beginTrial("c", 1.5);
        arbiter.retainTrial();
        arbiter.beginTrial("b", 1.5);
        arbiter.retainTrial();

        // b and c both cost 0.40, but b has levelRank 2 > 1
        assertEquals("b", arbiter.highestQualityCostActive().actionId());
        assertTrue(arbiter.rollbackGroup("group_b"));
        assertFalse(arbiter.isGroupActive("group_b"));
        assertTrue(arbiter.isGroupActive("group_a"));
        assertTrue(arbiter.isGroupActive("group_c"));
        assertEquals(1, b.rollbacks);
        assertEquals(0, a.rollbacks);
    }

    @Test
    void arbiterRollsBackOnApplyFailureOrException() {
        MultiActionArbiter arbiter = new MultiActionArbiter();
        StubAction failFalse = new StubAction("f", "gf", 1, 0.1);
        failFalse.applyResult = false;
        StubAction failThrow = new StubAction("t", "gt", 1, 0.1);
        failThrow.throwOnApply = true;
        arbiter.register(new MultiActionArbiter.Descriptor("f", "gf", 1, 0.1, failFalse));
        arbiter.register(new MultiActionArbiter.Descriptor("t", "gt", 1, 0.1, failThrow));

        assertFalse(arbiter.beginTrial("f", 1.0));
        assertEquals(1, failFalse.rollbacks);
        assertFalse(arbiter.isTrialInProgress());
        assertFalse(arbiter.hasActiveActions());

        assertThrows(IllegalStateException.class, () -> arbiter.beginTrial("t", 1.0));
        assertEquals(1, failThrow.rollbacks);
        assertFalse(arbiter.isTrialInProgress());
        assertFalse(arbiter.hasActiveActions());
    }

    // --- AdaptiveController ---

    private static AdaptiveController.Window window(String ctx, double frameMs, long startSec, long endSec, boolean gc) {
        return new AdaptiveController.Window(ctx, frameMs, 60, startSec * 1_000_000_000L, endSec * 1_000_000_000L,
                false, gc, false, false);
    }

    private static AdaptiveController driveToRetained(AdaptiveController controller, double highMs, double lowMs, double[] features) {
        // BALANCED requires 3 windows to observe, then 3 windows after apply (minDuration >= 3s)
        controller.tick(window("overworld", highMs, 1, 2, false), features, 2_000_000_000L);
        controller.tick(window("overworld", highMs, 2, 3, false), features, 3_000_000_000L);
        controller.tick(window("overworld", highMs, 3, 4, false), features, 4_000_000_000L);
        assertEquals(AdaptiveController.State.APPLIED, controller.state());

        controller.tick(window("overworld", lowMs, 4, 5, false), features, 5_000_000_000L);
        controller.tick(window("overworld", lowMs, 5, 6, false), features, 6_000_000_000L);
        controller.tick(window("overworld", lowMs, 6, 7, false), features, 7_000_000_000L);
        assertEquals(AdaptiveController.State.RETAINED, controller.state());
        return controller;
    }

    @Test
    void adaptiveControllerRetainedIgnoresSingleContaminatedWindow() {
        StubAction action = new StubAction("act", "grp", 1, 0.20);
        AdaptiveController controller = driveToRetained(
                new AdaptiveController(List.of(action), 16.6, PerformanceProfile.BALANCED),
                24.0, 14.0, null);

        controller.tick(window("overworld", 45.0, 7, 8, true), 8_000_000_000L);
        assertEquals(AdaptiveController.State.RETAINED, controller.state());
        assertEquals(0, action.rollbacks);
        assertEquals(1L, controller.rejectedObservations());
    }

    @Test
    void adaptiveControllerRetainedRollsBackOnSustainedTwoWindowRegression() {
        StubAction action = new StubAction("act", "grp", 1, 0.20);
        AdaptiveController controller = driveToRetained(
                new AdaptiveController(List.of(action), 16.6, PerformanceProfile.BALANCED),
                24.0, 14.0, null);

        // 1st mild regression window (> baseline 24 + max(0.75, 24*0.03) = 24.75) -> stays RETAINED
        controller.tick(window("overworld", 26.0, 7, 8, false), 8_000_000_000L);
        assertEquals(AdaptiveController.State.RETAINED, controller.state());
        assertEquals(0, action.rollbacks);

        // 2nd consecutive regression window -> rolls back
        controller.tick(window("overworld", 26.5, 8, 9, false), 9_000_000_000L);
        assertEquals(AdaptiveController.State.COOLDOWN, controller.state());
        assertEquals(1, action.rollbacks);
        assertEquals("sustained regression", controller.lastRollbackReason());
    }

    @Test
    void adaptiveControllerRestoresQualityAfterThreeLowPressureWindows() {
        StubAction action = new StubAction("act", "grp", 1, 0.20);
        AdaptiveController controller = driveToRetained(
                new AdaptiveController(List.of(action), 16.6, PerformanceProfile.BALANCED),
                24.0, 14.0, null);

        // targetMs * 0.85 = 14.11; 4 consecutive windows at 12.0ms restore quality with hysteresis
        controller.tick(window("overworld", 12.0, 7, 8, false), 8_000_000_000L);
        controller.tick(window("overworld", 12.0, 8, 9, false), 9_000_000_000L);
        controller.tick(window("overworld", 12.0, 9, 10, false), 10_000_000_000L);
        assertEquals(AdaptiveController.State.RETAINED, controller.state());

        controller.tick(window("overworld", 12.0, 10, 11, false), 11_000_000_000L);
        assertEquals(AdaptiveController.State.OBSERVING, controller.state());
        assertEquals(1, action.rollbacks);
        assertEquals("quality restored as pressure subsided", controller.lastRollbackReason());
    }

    @Test
    void adaptiveControllerRespectsConservativeProfileBudget() {
        StubAction qualityReducingAction = new StubAction("act", "grp", 1, 0.10);
        AdaptiveController controller = new AdaptiveController(
                List.of(qualityReducingAction), 16.6, PerformanceProfile.CONSERVATIVE);

        for (int s = 1; s <= 5; s++) {
            controller.tick(window("overworld", 30.0, s, s + 1, false), (s + 1) * 1_000_000_000L);
        }
        assertEquals(AdaptiveController.State.OBSERVING, controller.state());
        assertEquals(0, qualityReducingAction.applies);
    }

    @Test
    void adaptiveControllerAcceptsContextualFeaturesOnTick() {
        StubAction action = new StubAction("act", "grp", 1, 0.20);
        double[] features = {0.7, 0.4, 0.2, 0.8, 0.1, 0.1, 0.2, 0.0};
        AdaptiveController controller = driveToRetained(
                new AdaptiveController(List.of(action), 16.6, PerformanceProfile.BALANCED),
                24.0, 15.0, features);

        assertFalse(controller.snapshot().isEmpty());
        assertEquals(List.of("act"), controller.activeActionIds());
    }

    // --- FrameForecaster ---

    @Test
    void frameForecasterNotifyRegimeShiftAcceleratesAdaptation() {
        FrameForecaster withShift = new FrameForecaster();
        FrameForecaster withoutShift = new FrameForecaster();

        for (int i = 0; i < 40; i++) {
            withShift.observe(10.0);
            withoutShift.observe(10.0);
        }
        withShift.notifyRegimeShift();
        for (int i = 0; i < 8; i++) {
            withShift.observe(30.0);
            withoutShift.observe(30.0);
        }

        // With regime boost, error EMA adapts faster toward the new 30ms regime error
        assertNotEquals(withoutShift.modelMae(FrameForecaster.Model.EXPONENTIAL),
                withShift.modelMae(FrameForecaster.Model.EXPONENTIAL));
        assertTrue(withShift.modelMae(FrameForecaster.Model.EXPONENTIAL)
                > withoutShift.modelMae(FrameForecaster.Model.EXPONENTIAL));
    }

    @Test
    void frameForecasterConfidenceBoundedInZeroOne() {
        FrameForecaster forecaster = new FrameForecaster();
        assertEquals(0.0, forecaster.confidence(), 1e-9);

        for (int i = 0; i < 35; i++) {
            forecaster.observe(16.0);
        }
        double highConf = forecaster.confidence();
        assertTrue(highConf >= 0.0 && highConf <= 1.0);
        assertTrue(highConf > 0.8, "Expected high confidence on steady frames, got " + highConf);

        for (int i = 0; i < 20; i++) {
            forecaster.observe(i % 2 == 0 ? 5.0 : 55.0);
        }
        double noisyConf = forecaster.confidence();
        assertTrue(noisyConf >= 0.0 && noisyConf <= 1.0);
        assertTrue(noisyConf < highConf);
    }

    @Test
    void frameForecasterEnsembleForecastIsFiniteAndTracked() {
        FrameForecaster forecaster = new FrameForecaster();
        assertTrue(Double.isNaN(forecaster.ensembleForecast()));

        for (int i = 0; i < 50; i++) {
            assertTrue(forecaster.observe(14.0 + (i % 3) * 0.5));
            double ens = forecaster.ensembleForecast();
            assertTrue(Double.isFinite(ens) && ens >= 0.01 && ens <= 10000.0);
        }
        assertTrue(Double.isFinite(forecaster.ensembleMae()));
        assertFalse(forecaster.observe(Double.NaN));
        assertFalse(forecaster.observe(-1.0));
    }

    // --- WorkloadClassifier ---

    private static FeaturePipeline.Features features(
            int samples, double meanMs, double stutterRate, double particleRate,
            double entityLoad, double heapFraction, long gcDelta, boolean shadersActive
    ) {
        return new FeaturePipeline.Features(
                samples, meanMs, meanMs * 1.2, meanMs * 1.5, 1.0, 0.0,
                stutterRate, particleRate, entityLoad, 5.0, 0.1,
                heapFraction, gcDelta, shadersActive, 0.9, new double[FeaturePipeline.FEATURE_COUNT]
        );
    }

    @Test
    void workloadClassifierDetectsParticleEntityShaderAndChunkSignals() {
        var stable = new RegimeDetector.Status(RegimeDetector.Regime.STABLE, false, 0.0, 0.0, 0.0);
        var shifted = new RegimeDetector.Status(RegimeDetector.Regime.REGIME_SHIFT, true, 3.0, 5.0, 0.0);

        assertEquals(WorkloadClassifier.Kind.HIGH_PARTICLE_ACTIVITY,
                WorkloadClassifier.classify(features(60, 22.0, 0.0, 150.0, 20.0, 0.5, 0, false), stable).kind());
        assertEquals(WorkloadClassifier.Kind.HIGH_ENTITY_COUNT,
                WorkloadClassifier.classify(features(60, 22.0, 0.0, 30.0, 100.0, 0.5, 0, false), stable).kind());
        assertEquals(WorkloadClassifier.Kind.SHADERS_WITH_SLOW_FRAMES,
                WorkloadClassifier.classify(features(60, 22.0, 0.0, 30.0, 20.0, 0.5, 0, true), stable).kind());
        assertEquals(WorkloadClassifier.Kind.FRAME_TIME_SHIFT,
                WorkloadClassifier.classify(features(60, 22.0, 0.0, 30.0, 20.0, 0.5, 0, false), shifted).kind());
    }

    @Test
    void workloadClassifierDetectsMemoryGcAndMixedSignals() {
        var stable = new RegimeDetector.Status(RegimeDetector.Regime.STABLE, false, 0.0, 0.0, 0.0);

        assertEquals(WorkloadClassifier.Kind.MEMORY,
                WorkloadClassifier.classify(features(60, 20.0, 0.0, 10.0, 10.0, 0.92, 0, false), stable).kind());
        assertEquals(WorkloadClassifier.Kind.GARBAGE_COLLECTION,
                WorkloadClassifier.classify(features(60, 20.0, 0.05, 10.0, 10.0, 0.50, 2, false), stable).kind());
        assertEquals(WorkloadClassifier.Kind.MIXED,
                WorkloadClassifier.classify(features(60, 20.0, 0.05, 10.0, 10.0, 0.92, 2, false), stable).kind());
    }

    @Test
    void workloadClassifierReturnsUnknownOnInsufficientOrCalmSignals() {
        var stable = new RegimeDetector.Status(RegimeDetector.Regime.STABLE, false, 0.0, 0.0, 0.0);

        assertEquals(WorkloadClassifier.Kind.UNKNOWN,
                WorkloadClassifier.classify((FeaturePipeline.Features) null, stable).kind());
        assertEquals(WorkloadClassifier.Kind.UNKNOWN,
                WorkloadClassifier.classify(features(10, 22.0, 0.0, 200.0, 200.0, 0.95, 5, true), stable).kind());
        assertEquals(WorkloadClassifier.Kind.UNKNOWN,
                WorkloadClassifier.classify(features(60, 12.0, 0.0, 10.0, 10.0, 0.40, 0, false), stable).kind());
    }

    // --- CaieOverheadTracker ---

    @Test
    void caieOverheadTrackerAccumulatesAndComputesEmaWithoutDoubleCounting() {
        CaieOverheadTracker tracker = new CaieOverheadTracker();
        tracker.recordFullTick(1_000L, 2_000L, 500L, 1_500L);

        assertEquals(5_000L, tracker.totalCaieNanos());
        assertEquals(1L, tracker.tickCount());
        assertEquals(5.0, tracker.emaTickMicros(), 1e-9);
        assertEquals(5.0, tracker.meanTickMicros(), 1e-9);

        tracker.recordFullTick(2_000L, 4_000L, 1_000L, 3_000L);
        assertEquals(15_000L, tracker.totalCaieNanos());
        assertEquals(2L, tracker.tickCount());
        assertEquals(5.5, tracker.emaTickMicros(), 1e-9);
        assertEquals(7.5, tracker.meanTickMicros(), 1e-9);
    }

    @Test
    void caieOverheadTrackerClampsNegativeAndResetsCleanly() {
        CaieOverheadTracker tracker = new CaieOverheadTracker();
        tracker.recordFeatureExtract(-500L);
        tracker.recordForecast(1_000L);
        tracker.recordBandit(500L);
        tracker.recordControllerTick(500L);

        var snap = tracker.snapshot();
        assertEquals(0L, snap.featureExtractNanos());
        assertEquals(2_000L, snap.totalCaieNanos());

        tracker.reset();
        assertEquals(0L, tracker.totalCaieNanos());
        assertEquals(0L, tracker.tickCount());
        assertEquals(0.0, tracker.emaTickMicros(), 1e-9);
    }

    // --- LearningStore & LearningPersistence ---

    @Test
    void learningStoreV2RoundTripPreservesEstimates() throws Exception {
        Path file = tempDir.resolve("learning-v2.bin");
        Map<String, AdaptiveController.Estimate> data = Map.of(
                "overworld:particles_low", new AdaptiveController.Estimate(5, 3.2, 1.4),
                "nether:clouds_compact", new AdaptiveController.Estimate(2, 1.5, 0.2)
        );
        LearningStore.save(file, "fp_balanced_v1", data);
        Map<String, AdaptiveController.Estimate> loaded = LearningStore.load(file, "fp_balanced_v1");

        assertEquals(data, loaded);
    }

    @Test
    void learningStoreReadsV1AndFailsClosedOnCorruptionOrMismatch() throws Exception {
        Path v1File = tempDir.resolve("learning-v1.bin");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(0x43414945);
            out.writeInt(1); // VERSION_1
            out.writeUTF("fp_v1");
            out.writeInt(1);
            out.writeUTF("overworld:act");
            out.writeInt(3);
            out.writeDouble(2.5);
            out.writeDouble(0.5);
        }
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray());
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeLong(crc.getValue());
        }
        Files.write(v1File, bytes.toByteArray());

        Map<String, AdaptiveController.Estimate> loadedV1 = LearningStore.load(v1File, "fp_v1");
        assertEquals(1, loadedV1.size());
        assertEquals(2.5, loadedV1.get("overworld:act").mean(), 1e-9);

        // Wrong fingerprint -> empty
        assertTrue(LearningStore.load(v1File, "other_fp").isEmpty());

        // Corrupted byte -> empty
        byte[] corrupted = Files.readAllBytes(v1File);
        corrupted[corrupted.length - 1] ^= 0xFF;
        Files.write(v1File, corrupted);
        assertTrue(LearningStore.load(v1File, "fp_v1").isEmpty());
    }

    @Test
    void learningPersistenceLoadsSavesAndClosesCleanly() throws Exception {
        Path file = tempDir.resolve("persist.bin");
        List<Throwable> errors = new ArrayList<>();
        try (LearningPersistence persistence = new LearningPersistence(file, "fp_test", errors::add)) {
            Map<String, AdaptiveController.Estimate> initial = persistence.loaded().get(5, TimeUnit.SECONDS);
            assertTrue(initial.isEmpty());

            Map<String, AdaptiveController.Estimate> snapshot = Map.of(
                    "overworld:act", new AdaptiveController.Estimate(4, 2.0, 0.5)
            );
            assertTrue(persistence.save(snapshot));
            persistence.closeAsync().get(5, TimeUnit.SECONDS);

            assertTrue(persistence.isSaved(snapshot));
            assertEquals(snapshot, LearningStore.load(file, "fp_test"));
            assertTrue(errors.isEmpty());
        }
    }

    @Test
    void learningPersistenceResetGenerationProtectsAgainstStaleSave() throws Exception {
        Path file = tempDir.resolve("reset-race.bin");
        try (LearningPersistence persistence = new LearningPersistence(file, "fp_race", err -> fail(err))) {
            persistence.loaded().get(5, TimeUnit.SECONDS);
            Map<String, AdaptiveController.Estimate> stale = Map.of(
                    "overworld:stale", new AdaptiveController.Estimate(3, 4.0, 0.2)
            );
            persistence.save(stale);
            persistence.markReset();
            assertEquals(1L, persistence.resetGeneration());

            persistence.closeAsync().get(5, TimeUnit.SECONDS);
            assertFalse(persistence.isSaved(stale));
            assertTrue(LearningStore.load(file, "fp_race").isEmpty());
        }
    }

    // --- Adaptive Actions ---

    @Test
    void blockEntityDistanceAdaptiveActionLifecycleAndExternalModification() {
        AtomicBoolean authorized = new AtomicBoolean(true);
        AtomicBoolean compatible = new AtomicBoolean(true);
        AtomicBoolean pressure = new AtomicBoolean(true);
        double[] scale = {1.0};
        AtomicInteger clears = new AtomicInteger();

        var runtime = new BlockEntityDistanceAdaptiveAction.Runtime() {
            @Override public boolean authorized() { return authorized.get(); }
            @Override public boolean compatible() { return compatible.get(); }
            @Override public boolean blockEntityPressure() { return pressure.get(); }
            @Override public double currentScale() { return scale[0]; }
            @Override public double minimumScale() { return 0.50; }
            @Override public void applyDistanceScale(double s) { scale[0] = s; }
            @Override public void clearDistanceScale() { scale[0] = 1.0; clears.incrementAndGet(); }
        };

        var action = new BlockEntityDistanceAdaptiveAction(runtime, BlockEntityDistanceAdaptiveAction.Level.MODERATE);
        assertTrue(action.permitted());
        assertTrue(action.apply());
        assertEquals(0.70, scale[0], 1e-9);
        assertTrue(action.permitted());

        // External modification revokes permission and prevents rollback from clobbering user setting
        scale[0] = 0.90;
        assertFalse(action.permitted());
        action.rollback();
        assertEquals(0, clears.get());
        assertEquals(0.90, scale[0], 1e-9);

        // Normal rollback clears when unmodified
        scale[0] = 1.0;
        assertTrue(action.apply());
        action.rollback();
        assertEquals(1, clears.get());
        assertEquals(1.0, scale[0], 1e-9);
    }

    @Test
    void textureAnimationAdaptiveActionLifecycleAndExternalModification() {
        AtomicBoolean authorized = new AtomicBoolean(true);
        AtomicBoolean compatible = new AtomicBoolean(true);
        AtomicBoolean pressure = new AtomicBoolean(true);
        AtomicInteger interval = new AtomicInteger(1);
        AtomicInteger clears = new AtomicInteger();

        var runtime = new TextureAnimationAdaptiveAction.Runtime() {
            @Override public boolean authorized() { return authorized.get(); }
            @Override public boolean compatible() { return compatible.get(); }
            @Override public boolean animationPressure() { return pressure.get(); }
            @Override public int currentInterval() { return interval.get(); }
            @Override public int maximumInterval() { return 8; }
            @Override public void applyTickInterval(int i) { interval.set(i); }
            @Override public void clearTickInterval() { interval.set(1); clears.incrementAndGet(); }
        };

        var action = new TextureAnimationAdaptiveAction(runtime, TextureAnimationAdaptiveAction.Level.HALF_RATE);
        assertTrue(action.permitted());
        assertTrue(action.apply());
        assertEquals(2, interval.get());

        // External modification
        interval.set(4);
        assertFalse(action.permitted());
        action.rollback();
        assertEquals(0, clears.get());

        interval.set(1);
        assertTrue(action.apply());
        action.rollback();
        assertEquals(1, clears.get());
        assertEquals(1, interval.get());
    }

    @Test
    void ambientTickAdaptiveActionLifecycleAndExternalModification() {
        AtomicBoolean authorized = new AtomicBoolean(true);
        AtomicBoolean compatible = new AtomicBoolean(true);
        AtomicBoolean pressure = new AtomicBoolean(true);
        double[] scale = {1.0};
        AtomicInteger clears = new AtomicInteger();

        var runtime = new AmbientTickAdaptiveAction.Runtime() {
            @Override public boolean authorized() { return authorized.get(); }
            @Override public boolean compatible() { return compatible.get(); }
            @Override public boolean pressure() { return pressure.get(); }
            @Override public double currentScale() { return scale[0]; }
            @Override public double minimumScale() { return 0.25; }
            @Override public void applyAmbientScale(double s) { scale[0] = s; }
            @Override public void clearAmbientScale() { scale[0] = 1.0; clears.incrementAndGet(); }
        };

        var action = new AmbientTickAdaptiveAction(runtime, AmbientTickAdaptiveAction.Level.REDUCED);
        assertTrue(action.permitted());
        assertTrue(action.apply());
        assertEquals(0.65, scale[0], 1e-9);

        // External modification
        scale[0] = 0.80;
        assertFalse(action.permitted());
        action.rollback();
        assertEquals(0, clears.get());

        scale[0] = 1.0;
        assertTrue(action.apply());
        action.rollback();
        assertEquals(1, clears.get());
        assertEquals(1.0, scale[0], 1e-9);
    }

    @Test
    void cloudDistanceAdaptiveActionGatesAndLifecycle() {
        AtomicBoolean authorized = new AtomicBoolean(true);
        AtomicBoolean apiAvailable = new AtomicBoolean(true);
        AtomicBoolean compatible = new AtomicBoolean(true);
        AtomicBoolean cloudsVisible = new AtomicBoolean(true);
        AtomicInteger appliedChunks = new AtomicInteger(-1);
        AtomicInteger clears = new AtomicInteger();

        var runtime = new CloudDistanceAdaptiveAction.Runtime() {
            @Override public boolean authorized() { return authorized.get(); }
            @Override public boolean apiAvailable() { return apiAvailable.get(); }
            @Override public boolean compatible() { return compatible.get(); }
            @Override public boolean cloudsVisible() { return cloudsVisible.get(); }
            @Override public int minimumCloudChunks() { return 2; }
            @Override public int currentEffectiveRenderDistance() { return 12; }
            @Override public void applyCloudDistance(int chunks) { appliedChunks.set(chunks); }
            @Override public void clearCloudDistance() { appliedChunks.set(-1); clears.incrementAndGet(); }
        };

        var action = new CloudDistanceAdaptiveAction(runtime, CloudDistanceAdaptiveAction.Level.COMPACT);
        assertTrue(action.permitted());
        assertTrue(action.apply());
        assertEquals(4, appliedChunks.get());
        action.rollback();
        assertEquals(1, clears.get());
        assertEquals(-1, appliedChunks.get());

        apiAvailable.set(false);
        assertFalse(action.permitted());
        apiAvailable.set(true);
        cloudsVisible.set(false);
        assertFalse(action.permitted());
    }

    @Test
    void entityShadowAdaptiveActionLifecycleAndExternalModification() {
        AtomicBoolean authorized = new AtomicBoolean(true);
        AtomicBoolean compatible = new AtomicBoolean(true);
        AtomicBoolean pressure = new AtomicBoolean(true);
        AtomicBoolean shadowsEnabledInOptions = new AtomicBoolean(true);
        AtomicBoolean tempDisabled = new AtomicBoolean(false);

        var runtime = new EntityShadowAdaptiveAction.Runtime() {
            @Override public boolean authorized() { return authorized.get(); }
            @Override public boolean compatible() { return compatible.get(); }
            @Override public boolean entityPressure() { return pressure.get(); }
            @Override public boolean shadowsEnabledInOptions() { return shadowsEnabledInOptions.get(); }
            @Override public void setTemporaryShadowsDisabled(boolean disabled) { tempDisabled.set(disabled); }
            @Override public boolean isTemporaryShadowsDisabled() { return tempDisabled.get(); }
        };

        var action = new EntityShadowAdaptiveAction(runtime);
        assertTrue(action.permitted());
        assertTrue(action.apply());
        assertTrue(tempDisabled.get());
        assertTrue(action.permitted());

        // User disables shadows in options -> revokes permission and rollback always restores temporary flag to false
        shadowsEnabledInOptions.set(false);
        assertFalse(action.permitted());
        action.rollback();
        assertFalse(tempDisabled.get());
        assertFalse(shadowsEnabledInOptions.get());

        // Normal lifecycle restores temporary flag to false
        shadowsEnabledInOptions.set(true);
        assertTrue(action.apply());
        assertTrue(tempDisabled.get());
        action.rollback();
        assertFalse(tempDisabled.get());
    }

    // --- ModCompatibility ---

    @Test
    void modCompatibilityDetectsOculusAbsentAndUnknownWithoutIrisOnClasspath() {
        assertEquals(ModCompatibility.OculusState.ABSENT, ModCompatibility.detectOculusState(false));
        assertEquals(ModCompatibility.OculusState.UNKNOWN, ModCompatibility.detectOculusState(true));
        // Second call uses cached reflection lookup cleanly
        assertEquals(ModCompatibility.OculusState.UNKNOWN, ModCompatibility.detectOculusState(true));
    }

    @Test
    void modCompatibilityGatesRespectOculusStates() {
        for (ModCompatibility.OculusState state : ModCompatibility.OculusState.values()) {
            assertTrue(ModCompatibility.canAdjustParticleBudget(state));
            assertTrue(ModCompatibility.canAdjustEntityDistance(state));
            assertTrue(ModCompatibility.canAdjustAmbientTicks(state));

            boolean safe = state == ModCompatibility.OculusState.ABSENT
                    || state == ModCompatibility.OculusState.SHADERS_DISABLED;
            assertEquals(safe, ModCompatibility.canAdjustTextureAnimations(state));
            assertEquals(safe, ModCompatibility.canAdjustEntityShadows(state));
            assertEquals(safe, ModCompatibility.canAdjustCloudDistance(state));
            assertEquals(safe, ModCompatibility.canAdjustSectionDistance(state));
            assertEquals(safe, ModCompatibility.canAdjustBlockEntityDistance(state));
        }

        assertFalse(ModCompatibility.canAdjustParticleBudget(null));
        assertFalse(ModCompatibility.canAdjustEntityDistance(null));
        assertFalse(ModCompatibility.canAdjustTextureAnimations(null));
        assertFalse(ModCompatibility.canAdjustAmbientTicks(null));
        assertFalse(ModCompatibility.canAdjustBlockEntityDistance(null));
    }

    @Test
    void modCompatibilityDescribesRestrictionsClearly() {
        assertEquals("permitted",
                ModCompatibility.describeRestriction("cloud_distance", ModCompatibility.OculusState.ABSENT));
        assertTrue(ModCompatibility.describeRestriction("cloud_distance", ModCompatibility.OculusState.SHADERS_ENABLED)
                .contains("active"));
        assertTrue(ModCompatibility.describeRestriction("cloud_distance", ModCompatibility.OculusState.UNKNOWN)
                .contains("verified"));
    }
}
