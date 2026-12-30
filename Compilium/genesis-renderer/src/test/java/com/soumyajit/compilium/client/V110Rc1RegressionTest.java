package com.soumyajit.compilium.client;

import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.WorkloadClassifier;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.ml.CamlEngine;
import com.soumyajit.compilium.ml.CamlPrediction;
import com.soumyajit.compilium.ml.FeatureVector;
import com.soumyajit.compilium.ml.HeuristicWorkloadClassifier;
import com.soumyajit.compilium.ml.ServerCamlPredictor;
import com.soumyajit.compilium.ml.WorkloadCategory;
import com.soumyajit.compilium.optimization.ChunkReloadCoalescer;
import com.soumyajit.compilium.server.ServerAdvisory;
import com.soumyajit.compilium.server.ServerCaieEngine;
import com.soumyajit.compilium.server.ServerTickObserver;
import com.soumyajit.compilium.server.ServerWorkloadState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class V110Rc1RegressionTest {

    @Test
    void clientCamlConfidenceRecoversQuicklyAfterFrameShockUnderHighEntities() {
        CamlEngine engine = new CamlEngine(1000.0 / 240.0, 1);
        engine.setUseLearnedClassifier(false);
        CamlPrediction out = new CamlPrediction();

        // Warm up under normal 6 ms play
        for (int i = 0; i < 30; i++) {
            assertTrue(engine.observeAndPredict(
                    6.0, 6.0, 0.5, 0.0, 0.15, 0.0, false, 0.40, 0.0, false, 0.0, out
            ));
        }

        // Single severe TNT frame shock (95 ms) under 2000 entities (entityNorm = 1.0)
        assertTrue(engine.observeAndPredict(
                95.0, 12.0, 20.0, 0.0, 1.0, 0.5, false, 0.50, 0.0, false, 0.0, out
        ));
        assertTrue(out.isValid());
        assertEquals(WorkloadCategory.ENTITY_HEAVY, out.getCategory());

        // Settle at ~10 ms under 2000 entities — confidence must recover >= 0.60 within 10 windows (20s), not >60s
        double recoveredConf = 0.0;
        for (int i = 0; i < 10; i++) {
            assertTrue(engine.observeAndPredict(
                    10.0, 10.0, 1.0, 0.0, 1.0, 0.2, false, 0.50, 0.0, false, 0.0, out
            ));
            recoveredConf = Math.max(recoveredConf, out.getConfidence());
        }
        assertTrue(recoveredConf >= 0.60,
                "Expected client CAML confidence to recover >= 0.60 within 10 windows after 95ms shock, got " + recoveredConf);
        assertEquals(WorkloadCategory.ENTITY_HEAVY, out.getCategory());
    }

    @Test
    void contaminatedPostActionWindowDoesNotImmediatelyRevertOrBlacklistMitigation() {
        AtomicInteger applies = new AtomicInteger();
        AtomicInteger rollbacks = new AtomicInteger();
        AdaptiveController.Action action = new AdaptiveController.Action() {
            @Override public String id() { return "section_distance_moderate"; }
            @Override public boolean permitted() { return true; }
            @Override public boolean apply() { applies.incrementAndGet(); return true; }
            @Override public void rollback() { rollbacks.incrementAndGet(); }
        };

        AdaptiveController controller = new AdaptiveController(
                List.of(action), 1000.0 / 240.0, PerformanceProfile.AGGRESSIVE
        );
        controller.enableLivePolicy();

        long t = 1_000_000_000L;
        long step = 2_000_000_000L;
        int req = PerformanceProfile.AGGRESSIVE.requiredWindows();
        for (int i = 0; i < req; i++) {
            controller.tick(new AdaptiveController.Window("p0_e1_s0", 12.0, 120, t, t + step, false, false, false, false), t + step);
            t += step;
        }
        assertEquals(AdaptiveController.State.APPLIED, controller.state());
        assertEquals(1, applies.get());
        assertEquals(0, rollbacks.get());

        // Single contaminated window (gc=true) must NOT immediately roll back or reject
        controller.tick(new AdaptiveController.Window("p0_e1_s0", 18.0, 120, t, t + step, false, true, false, false), t + step);
        t += step;
        assertEquals(AdaptiveController.State.APPLIED, controller.state(),
                "Single contaminated window must retry instead of immediately reverting");
        assertEquals(0, rollbacks.get());
        assertEquals(0, controller.rejectedCount());

        // Exhaust bounded retry allowance (3 retries -> 4th contaminated window rolls back WITHOUT blacklisting/rejecting)
        for (int i = 0; i < 3; i++) {
            controller.tick(new AdaptiveController.Window("p0_e1_s0", 18.0, 120, t, t + step, false, true, false, false), t + step);
            t += step;
        }
        assertEquals(AdaptiveController.State.COOLDOWN, controller.state());
        assertEquals(1, rollbacks.get());
        assertEquals(0, controller.rejectedCount(),
                "Contaminated measurement exhaustion must NOT permanently increment rejected count");
    }

    @Test
    void totalParticleSpawnCounterAccumulatesUnconditionally() {
        long before = CosmeticParticleSettings.totalSpawnAttempts();
        for (int i = 0; i < 250; i++) {
            CosmeticParticleSettings.recordTotalSpawn();
        }
        long after = CosmeticParticleSettings.totalSpawnAttempts();
        assertEquals(250L, after - before);
    }

    @Test
    void entityHeavyCalibrationDistinguishesNormalVillageFromHeavyLoad() {
        HeuristicWorkloadClassifier classifier = new HeuristicWorkloadClassifier();
        FeatureVector fv = FeatureVector.forClient();
        double[] probs = new double[WorkloadCategory.COUNT];
        double target240 = 1000.0 / 240.0;

        // Normal 16-chunk village: ~180 entities -> entityNorm = 0.18, ~6.2 ms (160 FPS)
        fv.setClientFeatures(6.2, 6.2, 0.5, 0.0, 180.0 / 1000.0, 0.0, false, 0.45, 0.0, false, 0.0);
        WorkloadCategory villageCat = classifier.classify(fv, null, target240, probs);
        assertNotEquals(WorkloadCategory.ENTITY_HEAVY, villageCat,
                "Normal ~180 entity village load must not classify as ENTITY_HEAVY");

        WorkloadClassifier.Result villageSignal = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 6.2, target240, 0.0, Double.NaN, false, false, false,
                0, 0.0, 180.0, 0.45, 0L, false, null
        ));
        assertNotEquals(WorkloadClassifier.Kind.HIGH_ENTITY_COUNT, villageSignal.kind(),
                "Normal ~180 entity village load must not trigger HIGH_ENTITY_COUNT");

        // Heavy load: 1000+ entities -> entityNorm = 1.0
        fv.setClientFeatures(25.0, 22.0, 3.0, 0.0, 1.0, 0.2, false, 0.55, 0.0, false, 0.0);
        WorkloadCategory heavyCat = classifier.classify(fv, null, target240, probs);
        assertEquals(WorkloadCategory.ENTITY_HEAVY, heavyCat);
        assertTrue(classifier.getLastConfidence() >= 0.85,
                "Expected high confidence >= 0.85 for 1000+ entities, got " + classifier.getLastConfidence());
    }

    @Test
    void serverCamlStaysCalibratedOnTransientSpikeAndNeverEscalatesWithZeroOverloadTicks() {
        ServerCamlPredictor predictor = new ServerCamlPredictor(40.0, 0.90, 1);
        CamlPrediction out = new CamlPrediction();

        // Warm up with healthy 22 ms ticks
        for (int i = 0; i < 20; i++) {
            assertTrue(predictor.observeAndPredictTick(22.0, 22.0, 1.5, 0.1, 0.1, 0.40, out));
        }

        // Inject a single transient spike (e.g. save / chunk gen)
        assertTrue(predictor.observeAndPredictTick(75.0, 24.0, 12.0, 0.1, 0.3, 0.42, out));
        assertTrue(out.isValid());
        assertTrue(out.isTransientSpike());
        assertTrue(out.getConfidence() >= 0.35,
                "Expected non-collapsed confidence >= 0.35 on transient spike, got " + out.getConfidence());
        assertNotEquals(WorkloadCategory.SERVER_TICK_BOUND, out.getCategory(),
                "Healthy ewma < 30ms with transient spike must not misclassify as SERVER_TICK_BOUND");

        // ServerCaieEngine hysteresis audit: advisorySustained must NOT escalate STABLE -> SUSTAINED_PRESSURE when overloadTicks == 0
        AtomicReference<Double> heap = new AtomicReference<>(0.40);
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.10, 1, heap::get);
        ServerCaieEngine engine = new ServerCaieEngine(observer);
        engine.configure(true, true, 40.0, 60, 60, 0.85, 40, 20);
        engine.start();

        ServerAdvisory fakeSustained = new ServerAdvisory(
                true, false, false, true, false, 45.0, 1.12, 5.0, 0.85, "SERVER_TICK_BOUND", 0.85
        );
        ServerWorkloadState st = ServerWorkloadState.STOPPED;
        for (int i = 0; i < 45; i++) {
            // Healthy 36ms ticks (below 40ms target so consecutiveOverloadTicks == 0)
            st = engine.onTick(36.0, fakeSustained);
        }
        assertEquals(0, engine.observer().getConsecutiveOverloadTicks());
        assertNotEquals(ServerWorkloadState.SUSTAINED_PRESSURE, st,
                "Must not escalate upward to SUSTAINED_PRESSURE when overloadTicks == 0");
    }

    @Test
    void chunkReloadCoalescerHandlesLoadWorldAndDelayedViewDistanceSync() {
        // loadWorld(worldA, 16) -> reload(worldA, 16) within 250 ms
        assertTrue(ChunkReloadCoalescer.shouldSkipRedundantReload(true, true, true, 120_000_000L));
        // Delayed server view-distance sync matching already-applied distance (300-1500 ms)
        assertTrue(ChunkReloadCoalescer.shouldSkipRedundantViewDistanceReload(true, true, true, 900_000_000L));
        assertTrue(ChunkReloadCoalescer.shouldSkipRedundantViewDistanceReload(true, true, true, 1_400_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantViewDistanceReload(true, true, true, 1_600_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantViewDistanceReload(true, false, true, 900_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantViewDistanceReload(true, true, false, 900_000_000L));
    }
}
