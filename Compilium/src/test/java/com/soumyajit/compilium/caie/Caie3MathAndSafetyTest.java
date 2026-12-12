package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

final class Caie3MathAndSafetyTest {

    private static final int DIM = FeaturePipeline.FEATURE_COUNT;
    private static final int LEARNING_MAGIC = 0x43414945;

    // --- ContextualBanditPolicy: solveRidgeReference vs LinModel & robustness ---

    @Test
    void ridgeReferenceSolvesExactNormalEquationsAndAlignsWithBanditPolicy() {
        Random rng = new Random(20261206L);
        int n = 80;
        double[][] X = new double[n][DIM];
        double[] y = new double[n];
        double[] trueTheta = {1.5, -0.8, 2.2, 0.4, -1.1, 0.9, 1.3, -0.5};

        for (int i = 0; i < n; i++) {
            double dot = 0.0;
            for (int j = 0; j < DIM; j++) {
                X[i][j] = rng.nextDouble();
                dot += X[i][j] * trueTheta[j];
            }
            y[i] = dot;
        }

        double lambda = 1.0;
        double[] refTheta = ContextualBanditPolicy.solveRidgeReference(X, y, lambda);
        assertEquals(DIM, refTheta.length);

        // Verify (X^T X + lambda I) * refTheta == X^T y
        for (int i = 0; i < DIM; i++) {
            double lhs = lambda * refTheta[i];
            double rhs = 0.0;
            for (int row = 0; row < n; row++) {
                double xDotTheta = 0.0;
                for (int j = 0; j < DIM; j++) {
                    xDotTheta += X[row][j] * refTheta[j];
                }
                lhs += X[row][i] * xDotTheta;
                rhs += X[row][i] * y[row];
            }
            assertEquals(rhs, lhs, 1e-8, "Normal equation mismatch at index " + i);
        }

        ContextualBanditPolicy policy = new ContextualBanditPolicy();
        for (int i = 0; i < n; i++) {
            policy.recordOutcome("heavy", "act_a", y[i], X[i]);
        }

        // Held-out feature vectors: verify finite predictions and positive alignment with reference Ridge model.
        double[] highFeature = {0.9, 0.05, 0.95, 0.8, 0.05, 0.9, 0.9, 0.05};
        double[] lowFeature = {0.05, 0.95, 0.05, 0.05, 0.95, 0.05, 0.05, 0.95};

        double refHigh = dot(refTheta, highFeature);
        double refLow = dot(refTheta, lowFeature);
        assertTrue(refHigh > refLow);

        List<ContextualBanditPolicy.ActionScore> highScores = policy.score(
                "heavy",
                List.of(new ContextualBanditPolicy.ActionCandidate("act_a", 0.0, 0.0, true)),
                highFeature,
                false,
                1.0
        );
        List<ContextualBanditPolicy.ActionScore> lowScores = policy.score(
                "heavy",
                List.of(new ContextualBanditPolicy.ActionCandidate("act_a", 0.0, 0.0, true)),
                lowFeature,
                false,
                1.0
        );
        double policyHigh = highScores.get(0).expectedBenefitMs();
        double policyLow = lowScores.get(0).expectedBenefitMs();
        assertTrue(Double.isFinite(policyHigh));
        assertTrue(Double.isFinite(policyLow));
        assertTrue(policyHigh > policyLow, "Expected policyHigh > policyLow, got " + policyHigh + " vs " + policyLow);
    }

    @Test
    void banditPolicyHandlesCollinearNearSingularNanInfAndExtremeRewardsSafely() {
        ContextualBanditPolicy policy = new ContextualBanditPolicy();

        // Collinear / identical feature rows
        double[] collinear = {0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5};
        for (int i = 0; i < 20; i++) {
            policy.recordOutcome("collinear_ctx", "act_c", 1.25, collinear);
        }

        // Near-singular tiny features
        double[] nearZero = {1e-12, 0.0, 1e-12, 0.0, 0.0, 0.0, 0.0, 0.0};
        for (int i = 0; i < 10; i++) {
            policy.recordOutcome("collinear_ctx", "act_c", 0.5, nearZero);
        }

        // NaN / Inf features and rewards must not poison model state
        double[] nanFeatures = {Double.NaN, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8};
        double[] infFeatures = {0.1, Double.POSITIVE_INFINITY, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8};
        policy.recordOutcome("collinear_ctx", "act_c", Double.NaN, collinear);
        policy.recordOutcome("collinear_ctx", "act_c", Double.POSITIVE_INFINITY, collinear);
        policy.recordOutcome("collinear_ctx", "act_c", Double.NEGATIVE_INFINITY, collinear);
        policy.recordOutcome("collinear_ctx", "act_c", 2.0, nanFeatures);
        policy.recordOutcome("collinear_ctx", "act_c", 2.0, infFeatures);

        // Extreme finite rewards should remain bounded by MAX_THETA_NORM
        for (int i = 0; i < 10; i++) {
            policy.recordOutcome("extreme_ctx", "act_e", 1e9, collinear);
        }

        double netCollinear = policy.scoreNetUtility(
                "collinear_ctx", "act_c", 0.1, 0.02, true, collinear, 0.25, 1.0, true, 1.0);
        double netExtreme = policy.scoreNetUtility(
                "extreme_ctx", "act_e", 0.1, 0.02, true, collinear, 0.25, 1.0, true, 1.0);
        assertTrue(Double.isFinite(netCollinear));
        assertTrue(Double.isFinite(netExtreme));

        assertThrows(IllegalArgumentException.class,
                () -> ContextualBanditPolicy.solveRidgeReference(new double[][]{{Double.NaN}}, new double[]{1.0}, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> ContextualBanditPolicy.solveRidgeReference(new double[][]{{1.0}}, new double[]{1.0}, 0.0));
    }

    // --- QualityRewardModel ---

    @Test
    void qualityRewardModelCapturesTailLatencyAndDiminishingReturns() {
        double meanOnly = QualityRewardModel.evaluate(
                20.0, 18.0,
                20.0, 18.0,
                20.0, 18.0,
                0.0, 0.0,
                0.2, 0.05,
                0.5, 1.0, 1.0
        );
        double withTailImprovement = QualityRewardModel.evaluate(
                20.0, 18.0,
                40.0, 22.0,
                60.0, 26.0,
                0.10, 0.02,
                0.2, 0.05,
                0.5, 1.0, 1.0
        );
        assertTrue(withTailImprovement > meanOnly);

        // Non-finite core means fail closed to 0.0; extreme finite values clamp to +/-10000
        assertEquals(0.0, QualityRewardModel.evaluate(Double.NaN, 16.0, 0.1, 0.0, 0.4, 1.0));
        assertEquals(10_000.0, QualityRewardModel.evaluate(100_000.0, 1.0, 0.0, 0.0, 1.0, 1.0));
        assertEquals(-10_000.0, QualityRewardModel.evaluate(1.0, 100_000.0, 0.0, 0.0, 1.0, 1.0));

        // Diminishing returns
        assertEquals(1.0, QualityRewardModel.computeDiminishingFactor(0), 1e-9);
        assertEquals(1.0, QualityRewardModel.computeDiminishingFactor(1), 1e-9);
        assertEquals(1.0 / 1.2, QualityRewardModel.computeDiminishingFactor(2), 1e-9);
        assertEquals(1.0 / 1.4, QualityRewardModel.computeDiminishingFactor(3), 1e-9);
        assertTrue(QualityRewardModel.computeDiminishingFactor(4) < QualityRewardModel.computeDiminishingFactor(3));

        assertEquals(2.00, QualityRewardModel.qualityWeightFor(PerformanceProfile.CONSERVATIVE));
        assertEquals(1.25, QualityRewardModel.qualityWeightFor(PerformanceProfile.BALANCED));
        assertEquals(0.90, QualityRewardModel.qualityWeightFor(PerformanceProfile.PERFORMANCE));
        assertEquals(0.65, QualityRewardModel.qualityWeightFor(PerformanceProfile.AGGRESSIVE));
        assertEquals(1.25, QualityRewardModel.qualityWeightFor(null));
    }

    // --- MultiActionArbiter ---

    @Test
    void multiActionArbiterEnforcesDiminishingReturnsAndCachesActiveDescriptors() {
        MultiActionArbiter arbiter = new MultiActionArbiter();
        AtomicInteger rollbacks = new AtomicInteger();
        arbiter.register(new MultiActionArbiter.Descriptor(
                "act1", "grp1", 1, 0.40, stubAction("act1", rollbacks)));
        arbiter.register(new MultiActionArbiter.Descriptor(
                "act2", "grp2", 1, 0.40, stubAction("act2", rollbacks)));

        assertEquals(1.0, arbiter.interactionPenaltyFactor(), 1e-9);
        List<MultiActionArbiter.Descriptor> empty1 = arbiter.activeDescriptors();
        List<MultiActionArbiter.Descriptor> empty2 = arbiter.activeDescriptors();
        assertSame(empty1, empty2);
        assertTrue(empty1.isEmpty());

        // Budget 0.85: raw 0.40 + 0.40 = 0.80 <= 0.85, but stacking adds 1.2x interaction penalty -> 0.40 + 0.48 = 0.88 > 0.85
        assertTrue(arbiter.beginTrial("act1", 0.85));
        arbiter.retainTrial();
        assertEquals(1.2, arbiter.interactionPenaltyFactor(), 1e-9);
        assertFalse(arbiter.canTrial("act2", 0.85));
        assertTrue(arbiter.canTrial("act2", 0.90));

        List<MultiActionArbiter.Descriptor> active1 = arbiter.activeDescriptors();
        List<MultiActionArbiter.Descriptor> active2 = arbiter.activeDescriptors();
        assertSame(active1, active2);
        assertEquals(1, active1.size());

        assertTrue(arbiter.beginTrial("act2", 0.90));
        arbiter.retainTrial();
        assertEquals(2, arbiter.activeDescriptors().size());
        assertEquals(1.4, arbiter.interactionPenaltyFactor(), 1e-9);

        arbiter.rollbackAll();
        assertEquals(2, rollbacks.get());
        assertTrue(arbiter.activeDescriptors().isEmpty());
    }

    // --- CaieSafetySupervisor ---

    @Test
    void safetySupervisorTripsOnEachInvariantAndResetsCleanly() {
        CaieSafetySupervisor supervisor = new CaieSafetySupervisor();
        assertTrue(supervisor.isSafeToOperate());
        assertFalse(supervisor.isTripped());

        // 1. Telemetry trip (5 consecutive invalid)
        for (int i = 0; i < CaieSafetySupervisor.DEFAULT_MAX_INVALID_TELEMETRY - 1; i++) {
            assertTrue(supervisor.observeTelemetry(Double.NaN));
        }
        assertTrue(supervisor.observeTelemetry(16.6)); // valid resets streak
        for (int i = 0; i < CaieSafetySupervisor.DEFAULT_MAX_INVALID_TELEMETRY; i++) {
            supervisor.observeTelemetry(-1.0);
        }
        assertTrue(supervisor.isTripped());
        assertTrue(supervisor.lastSafetyTripReason().contains("telemetry"));
        supervisor.reset();
        assertFalse(supervisor.isTripped());
        assertEquals("none", supervisor.lastSafetyTripReason());

        // 2. Overhead trip (10 consecutive > 500 us)
        for (int i = 0; i < CaieSafetySupervisor.DEFAULT_SUSTAINED_OVERHEAD_TICKS - 1; i++) {
            assertTrue(supervisor.observeOverhead(600.0));
        }
        assertFalse(supervisor.observeOverhead(600.0));
        assertTrue(supervisor.isTripped());
        assertTrue(supervisor.lastSafetyTripReason().contains("overhead"));
        supervisor.reset();

        // 3. Rollback failure trip (2 consecutive)
        assertTrue(supervisor.observeRollbackResult(false));
        assertFalse(supervisor.observeRollbackResult(false));
        assertTrue(supervisor.isTripped());
        assertTrue(supervisor.lastSafetyTripReason().contains("rollback"));
        supervisor.reset();

        // 4. Oscillation trip (4 within window)
        long t0 = 1_000_000_000L;
        assertTrue(supervisor.observeActionTransition(t0));
        assertTrue(supervisor.observeActionTransition(t0 + 1_000_000L));
        assertTrue(supervisor.observeActionTransition(t0 + 2_000_000L));
        assertFalse(supervisor.observeActionTransition(t0 + 3_000_000L));
        assertTrue(supervisor.isTripped());
        assertTrue(supervisor.lastSafetyTripReason().contains("oscillation"));
        supervisor.reset();

        // 5. Model state trip (immediate)
        assertFalse(supervisor.observeModelState(false));
        assertTrue(supervisor.isTripped());
        assertTrue(supervisor.lastSafetyTripReason().contains("model"));
        supervisor.reset();
        assertTrue(supervisor.isSafeToOperate());
    }

    // --- HardwareCapabilityProfile ---

    @Test
    void hardwareCapabilityProfileClassifiesGpuMemoryAndFingerprintBuckets() {
        assertEquals("dedicated", HardwareCapabilityProfile.classifyGpuHint("NVIDIA GeForce RTX 4070"));
        assertEquals("dedicated", HardwareCapabilityProfile.classifyGpuHint("AMD Radeon RX 7800 XT"));
        assertEquals("dedicated", HardwareCapabilityProfile.classifyGpuHint("Intel Arc A770"));
        assertEquals("integrated", HardwareCapabilityProfile.classifyGpuHint("Intel(R) UHD Graphics 730"));
        assertEquals("integrated", HardwareCapabilityProfile.classifyGpuHint("Apple M2"));
        assertEquals("integrated", HardwareCapabilityProfile.classifyGpuHint("llvmpipe (LLVM 15.0.7)"));
        assertEquals("unknown", HardwareCapabilityProfile.classifyGpuHint(null));
        assertEquals("unknown", HardwareCapabilityProfile.classifyGpuHint("   "));
        assertEquals("unknown", HardwareCapabilityProfile.classifyGpuHint("Custom Renderer"));

        HardwareCapabilityProfile lowMem = new HardwareCapabilityProfile(
                4, HardwareCapabilityProfile.LOW_MEMORY_THRESHOLD_BYTES, 512L * 1024 * 1024, "Intel UHD 730", false);
        assertTrue(lowMem.isLowMemory());
        assertTrue(lowMem.isIntegratedGpu());
        assertEquals("c4_lowmem_integrated_vanilla", lowMem.toFingerprintBucket());

        HardwareCapabilityProfile highEnd = new HardwareCapabilityProfile(
                16, 8L * 1024 * 1024 * 1024, 2L * 1024 * 1024 * 1024, "NVIDIA RTX 4080", true);
        assertFalse(highEnd.isLowMemory());
        assertFalse(highEnd.isIntegratedGpu());
        assertEquals("c16_stdmem_dedicated_shaders", highEnd.toFingerprintBucket());
    }

    // --- LearningStore migration, CRC corruption & LearningPersistence race ---

    @Test
    void learningStoreMigratesV1AndV2ToV3AndRejectsCrcCorruption(@TempDir Path tempDir) throws Exception {
        String fp = "c4_stdmem_integrated_vanilla";
        String key = "heavy:act1";

        // v1 snapshot
        Path v1Path = tempDir.resolve("v1.bin");
        writeLegacySnapshot(v1Path, 1, fp, key, 5, 2.5, 1.2);
        Map<String, AdaptiveController.Estimate> loadedV1 = LearningStore.load(v1Path, fp);
        assertEquals(1, loadedV1.size());
        assertEquals(5, loadedV1.get(key).count());
        assertEquals(2.5, loadedV1.get(key).mean(), 1e-9);

        // v2 snapshot
        Path v2Path = tempDir.resolve("v2.bin");
        writeLegacySnapshot(v2Path, 2, fp, key, 7, 3.1, 0.8);
        Map<String, AdaptiveController.Estimate> loadedV2 = LearningStore.load(v2Path, fp);
        assertEquals(1, loadedV2.size());
        assertEquals(7, loadedV2.get(key).count());
        assertEquals(3.1, loadedV2.get(key).mean(), 1e-9);

        // v3 roundtrip & modelVersion validation
        Path v3Path = tempDir.resolve("v3.bin");
        LearningStore.save(v3Path, fp, loadedV2, 3);
        assertEquals(loadedV2, LearningStore.load(v3Path, fp, 3));
        assertTrue(LearningStore.load(v3Path, fp, 4).isEmpty());

        // CRC corruption fails closed
        byte[] bytes = Files.readAllBytes(v3Path);
        bytes[bytes.length - 1] ^= 0x5A;
        Files.write(v3Path, bytes);
        assertTrue(LearningStore.load(v3Path, fp, 3).isEmpty());
    }

    @Test
    void learningPersistenceConcurrentMarkResetPreventsStaleSaveResurrection(@TempDir Path tempDir) throws Exception {
        Path storePath = tempDir.resolve("learning.bin");
        String fp = "c4_stdmem_integrated_vanilla";
        AtomicBoolean failed = new AtomicBoolean(false);

        try (LearningPersistence persistence = new LearningPersistence(storePath, fp, err -> failed.set(true))) {
            persistence.loaded().get(5, TimeUnit.SECONDS);

            Map<String, AdaptiveController.Estimate> staleData = Map.of(
                    "heavy:act1", new AdaptiveController.Estimate(4, 1.8, 0.4)
            );
            CountDownLatch start = new CountDownLatch(1);
            Thread saver = new Thread(() -> {
                try {
                    start.await(2, TimeUnit.SECONDS);
                    for (int i = 0; i < 40; i++) {
                        persistence.save(staleData);
                    }
                } catch (InterruptedException ignored) { }
            });
            Thread resetter = new Thread(() -> {
                try {
                    start.await(2, TimeUnit.SECONDS);
                    for (int i = 0; i < 40; i++) {
                        persistence.markReset();
                    }
                } catch (InterruptedException ignored) { }
            });

            saver.start();
            resetter.start();
            start.countDown();
            saver.join(5000);
            resetter.join(5000);

            // Final reset after all save submissions guarantees any subsequently executed queued task is skipped.
            persistence.markReset();
            persistence.closeAsync().get(5, TimeUnit.SECONDS);

            assertFalse(failed.get());
            assertTrue(persistence.resetGeneration() >= 41);
            assertFalse(persistence.isSaved(staleData));
        }
    }

    private static void writeLegacySnapshot(
            Path path,
            int version,
            String fingerprint,
            String key,
            int count,
            double mean,
            double m2
    ) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(LEARNING_MAGIC);
            out.writeInt(version);
            out.writeUTF(fingerprint);
            out.writeInt(1);
            out.writeUTF(key);
            out.writeInt(count);
            out.writeDouble(mean);
            out.writeDouble(m2);
            if (version == 2) {
                out.writeLong(System.currentTimeMillis());
                out.writeDouble(0.75);
            }
        }
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray());
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeLong(crc.getValue());
        }
        Files.write(path, bytes.toByteArray());
    }

    private static AdaptiveController.Action stubAction(String id, AtomicInteger rollbacks) {
        return new AdaptiveController.Action() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public boolean permitted() {
                return true;
            }

            @Override
            public boolean apply() {
                return true;
            }

            @Override
            public void rollback() {
                rollbacks.incrementAndGet();
            }
        };
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0.0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }
}
