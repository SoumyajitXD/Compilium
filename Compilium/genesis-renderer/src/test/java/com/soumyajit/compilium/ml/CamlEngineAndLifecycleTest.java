package com.soumyajit.compilium.ml;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CamlEngineAndLifecycleTest {

    @Test
    void coldStartWarmupAndSafeFallback() {
        CamlEngine engine = new CamlEngine();
        CamlPrediction pred = new CamlPrediction();

        boolean ok = engine.observeAndPredict(
                14.5, 14.5, 0.2, 0.05, 0.1, 0.02, false, 0.4, 0.0, false, 0.2, pred
        );
        assertTrue(ok);
        assertTrue(pred.isValid());
        assertTrue(pred.isInWarmup());
        assertEquals(0.0, pred.getConfidence(), 1e-12);
        assertEquals(14.5, pred.getPredictedTimeMs(), 0.01);
        assertEquals(WorkloadCategory.STABLE, pred.getCategory());

        for (int i = 0; i < 25; i++) {
            assertTrue(engine.observeAndPredict(
                    15.0, 15.0, 0.2, 0.05, 0.1, 0.02, false, 0.4, 0.0, false, 0.2, pred
            ));
        }
        assertFalse(pred.isInWarmup());
        assertTrue(engine.isWarmupComplete());
        assertTrue(pred.getConfidence() > 0.7);
    }

    @Test
    void confidenceCalibrationReflectsWarmupOodAndNoise() {
        Random rng = new Random(7L);
        CamlEngine clean = new CamlEngine();
        CamlEngine noisy = new CamlEngine();
        CamlPrediction pClean = new CamlPrediction();
        CamlPrediction pNoisy = new CamlPrediction();

        // Warm both engines on different noise levels
        for (int i = 0; i < 120; i++) {
            double cMs = 15.0 + rng.nextGaussian() * 0.25;
            double nMs = Math.max(2.0, 15.0 + rng.nextGaussian() * 7.5);
            clean.observeAndPredict(cMs, 15.0, 0.3, 0.1, 0.1, 0.05, false, 0.4, 0.0, false, 0.2, pClean);
            noisy.observeAndPredict(nMs, 15.0, 6.0, 0.1, 0.1, 0.05, false, 0.4, 0.0, false, 0.2, pNoisy);
        }

        double warmCleanConf = pClean.getConfidence();
        double warmNoisyConf = pNoisy.getConfidence();
        assertTrue(warmCleanConf > 0.75, "Clean warm confidence too low: " + warmCleanConf);
        assertTrue(warmCleanConf > warmNoisyConf + 0.15,
                "Expected clean conf (" + warmCleanConf + ") > noisy conf (" + warmNoisyConf + ")");

        // OOD / extreme outlier drops confidence significantly
        CamlPrediction pOod = new CamlPrediction();
        FeatureVector ood = FeatureVector.forClient();
        ood.setClientFeatures(180.0, 15.0, 80.0, 5.0, 8.0, 6.0, false, 0.95, 60.0, true, 2.5);
        clean.predictOnly(ood, pOod);
        assertTrue(pOod.isOutlier());
        assertTrue(pOod.getConfidence() < warmCleanConf * 0.5,
                "Expected OOD conf (" + pOod.getConfidence() + ") << warm conf (" + warmCleanConf + ")");
    }

    @Test
    void lifecycleResetsPreventCrossContamination() {
        CamlEngine engine = new CamlEngine();
        CamlPrediction pred = new CamlPrediction();

        // World A: heavy shader rendering ~45ms
        for (int i = 0; i < 60; i++) {
            engine.observeAndPredict(45.0, 45.0, 1.0, 0.2, 0.3, 0.2, false, 0.6, 0.0, true, 0.4, pred);
        }
        assertTrue(pred.getPredictedTimeMs() > 35.0);

        // Exit world -> full clean reset
        engine.onLifecycleEvent(CamlLifecycleEvent.WORLD_EXIT);
        assertEquals(0L, engine.getObservationCount());
        assertEquals(0L, engine.getUpdateCount());
        assertFalse(engine.isWarmupComplete());

        // World B: lightweight menu/world ~10ms must NOT inherit 45ms bias
        engine.observeAndPredict(10.0, 10.0, 0.2, 0.05, 0.05, 0.01, false, 0.3, 0.0, false, 0.1, pred);
        assertEquals(10.0, pred.getPredictedTimeMs(), 0.05);
        assertTrue(pred.isInWarmup());

        // Shader change soft reset clears pending sequence and re-enters partial warmup
        for (int i = 0; i < 40; i++) {
            engine.observeAndPredict(10.0, 10.0, 0.2, 0.05, 0.05, 0.01, false, 0.3, 0.0, false, 0.1, pred);
        }
        assertTrue(engine.isWarmupComplete());
        engine.onLifecycleEvent(CamlLifecycleEvent.SHADER_CHANGE);
        assertFalse(engine.isWarmupComplete());
    }

    @Test
    void memoryFootprintStrictlyUnder256KiB() {
        CamlEngine client = new CamlEngine();
        ServerCamlPredictor server = new ServerCamlPredictor();

        long clientBytes = client.estimatedMemoryBytes();
        long serverBytes = server.estimatedMemoryBytes();

        assertTrue(clientBytes > 0 && clientBytes < 256L * 1024L,
                "Client memory exceeded 256 KiB: " + clientBytes);
        assertTrue(serverBytes > 0 && serverBytes < 256L * 1024L,
                "Server memory exceeded 256 KiB: " + serverBytes);
    }

    @Test
    void zeroAllocationSteadyStateHotPath() {
        CamlEngine client = new CamlEngine();
        ServerCamlPredictor server = new ServerCamlPredictor();
        CamlPrediction pred = new CamlPrediction();
        CamlStats stats = new CamlStats();

        // Warmup JVM JIT and engine state thoroughly so C2 compilation finishes before measuring
        for (int i = 0; i < 20_000; i++) {
            client.observeAndPredict(15.0 + (i % 5) * 0.2, 15.4, 0.5, 0.1, 0.2, 0.05, false, 0.4, 0.0, false, 0.25, pred);
            server.observeAndPredictTick(20.0 + (i % 4), 21.0, 1.0, 0.2, 0.1, 0.4, pred);
            client.fillStats(stats);
        }

        java.lang.management.ThreadMXBean base = ManagementFactory.getThreadMXBean();
        if (base instanceof ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
            sunBean.setThreadAllocatedMemoryEnabled(true);
            long tid = Thread.currentThread().getId();

            long cBefore = sunBean.getThreadAllocatedBytes(tid);
            for (int i = 0; i < 10_000; i++) {
                client.observeAndPredict(15.2, 15.3, 0.4, 0.1, 0.2, 0.05, false, 0.4, 0.0, false, 0.25, pred);
            }
            long cAlloc = sunBean.getThreadAllocatedBytes(tid) - cBefore;

            long sBefore = sunBean.getThreadAllocatedBytes(tid);
            for (int i = 0; i < 10_000; i++) {
                server.observeAndPredictTick(20.5, 20.5, 0.8, 0.2, 0.1, 0.4, pred);
            }
            long sAlloc = sunBean.getThreadAllocatedBytes(tid) - sBefore;

            long stBefore = sunBean.getThreadAllocatedBytes(tid);
            for (int i = 0; i < 10_000; i++) {
                client.fillStats(stats);
            }
            long stAlloc = sunBean.getThreadAllocatedBytes(tid) - stBefore;

            assertEquals(0L, cAlloc, "Client hot path allocated " + cAlloc + " bytes");
            assertEquals(0L, sAlloc, "Server hot path allocated " + sAlloc + " bytes");
            assertEquals(0L, stAlloc, "fillStats allocated " + stAlloc + " bytes");
        }
    }

    @Test
    void deterministicReplayProducesBitIdenticalResults() {
        CamlEngine e1 = new CamlEngine();
        CamlEngine e2 = new CamlEngine();
        CamlPrediction p1 = new CamlPrediction();
        CamlPrediction p2 = new CamlPrediction();
        Random r1 = new Random(2026L);
        Random r2 = new Random(2026L);

        for (int i = 0; i < 300; i++) {
            double f1 = 12.0 + r1.nextDouble() * 12.0;
            double f2 = 12.0 + r2.nextDouble() * 12.0;
            double c1 = r1.nextDouble();
            double c2 = r2.nextDouble();
            e1.observeAndPredict(f1, 16.0, 2.0, c1, 0.3, 0.1, false, 0.5, 0.0, false, 0.3, p1);
            e2.observeAndPredict(f2, 16.0, 2.0, c2, 0.3, 0.1, false, 0.5, 0.0, false, 0.3, p2);

            assertEquals(Double.doubleToLongBits(p1.getPredictedTimeMs()),
                    Double.doubleToLongBits(p2.getPredictedTimeMs()));
            assertEquals(Double.doubleToLongBits(p1.getConfidence()),
                    Double.doubleToLongBits(p2.getConfidence()));
            assertEquals(p1.getCategory(), p2.getCategory());
        }
        assertEquals(Double.doubleToLongBits(e1.getEwmaRmse()), Double.doubleToLongBits(e2.getEwmaRmse()));
    }

    @Test
    void updateStrideLimitsWeightUpdates() {
        CamlEngine engine = new CamlEngine(16.67, 4);
        CamlPrediction pred = new CamlPrediction();
        for (int i = 0; i < 100; i++) {
            engine.observeAndPredict(16.0, 16.0, 0.5, 0.1, 0.1, 0.05, false, 0.4, 0.0, false, 0.2, pred);
        }
        assertEquals(100L, engine.getObservationCount());
        assertTrue(engine.getUpdateCount() <= 25L,
                "Expected throttled updates <= 25, got " + engine.getUpdateCount());
    }

    @Test
    void serverPredictorIsolationAndOverloadDetection() {
        CamlEngine client = new CamlEngine();
        ServerCamlPredictor server = new ServerCamlPredictor();
        CamlPrediction cp = new CamlPrediction();
        CamlPrediction sp = new CamlPrediction();

        // Warm server on healthy 20ms ticks
        for (int i = 0; i < 30; i++) {
            server.observeAndPredictTick(20.0, 20.0, 1.0, 0.2, 0.1, 0.4, sp);
        }
        assertFalse(sp.isSustainedOverload());
        assertFalse(sp.isTransientSpike());
        assertEquals(WorkloadCategory.STABLE, sp.getCategory());

        // Hammer client with 90ms + resets; server state must be untouched
        for (int i = 0; i < 40; i++) {
            client.observeAndPredict(90.0, 90.0, 5.0, 1.0, 1.0, 1.0, false, 0.9, 10.0, true, 1.5, cp);
        }
        client.onLifecycleEvent(CamlLifecycleEvent.RESET);
        assertEquals(30L, server.getObservationCount());
        assertTrue(server.isWarmupComplete());

        // Single transient server spike -> transientSpike=true, sustainedOverload=false
        server.observeAndPredictTick(62.0, 20.0, 2.0, 0.3, 0.8, 0.45, sp);
        assertTrue(sp.isTransientSpike());
        assertFalse(sp.isSustainedOverload());
        assertEquals(WorkloadCategory.TRANSIENT_LOADING, sp.getCategory());

        // Sustained overload (>= 10 consecutive ticks above 45ms)
        for (int i = 0; i < 12; i++) {
            server.observeAndPredictTick(58.0, 48.0, 3.0, 0.7, 0.4, 0.5, sp);
        }
        assertTrue(sp.isSustainedOverload());
        assertFalse(sp.isTransientSpike());
        assertEquals(WorkloadCategory.SERVER_TICK_BOUND, sp.getCategory());

        // Server stop resets completely
        server.onLifecycleEvent(CamlLifecycleEvent.SERVER_STOP);
        assertEquals(0L, server.getObservationCount());
        assertFalse(server.isSustainedOverload());
        assertFalse(server.isWarmupComplete());
    }
}
