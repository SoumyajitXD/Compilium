package com.soumyajit.compilium.client;

import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.WorkloadClassifier;
import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.config.ConfigMigration;
import com.soumyajit.compilium.config.ConfigTransactions;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.ml.CamlEngine;
import com.soumyajit.compilium.ml.CamlLifecycleEvent;
import com.soumyajit.compilium.ml.CamlPrediction;
import com.soumyajit.compilium.ml.CamlStats;
import com.soumyajit.compilium.ml.ServerCamlPredictor;
import com.soumyajit.compilium.ml.WorkloadCategory;
import com.soumyajit.compilium.optimization.ChunkReloadCoalescer;
import com.soumyajit.compilium.optimization.CosmeticParticleBudget;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.server.ServerAdvisory;
import com.soumyajit.compilium.server.ServerCaieEngine;
import com.soumyajit.compilium.server.ServerTickObserver;
import com.soumyajit.compilium.server.ServerWorkloadState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class V110Rc1SoakAndFuzzTest {

    // -------------------------------------------------------------------------
    // Workstream 1A: Legacy Migration, Explicit-False Preservation, Recovery
    // -------------------------------------------------------------------------

    @Test
    void legacySchema2AllFalseOptimizationDefaultsUpgradeToTrue(@TempDir Path dir) throws Exception {
        Map<String, String> legacy = new LinkedHashMap<>();
        legacy.put("general.configVersion", "2");
        legacy.put("general.profile", "AGGRESSIVE");
        legacy.put("adaptive.enabled", "true");
        legacy.put("adaptive.targetFps", "240");
        for (String key : ConfigMigration.CORE_OPTIMIZATION_KEYS) {
            legacy.put(key, "false");
        }
        Path dat = dir.resolve("compilium-settings.dat");
        writeRawSettingsDat(dat, 2, legacy);

        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        assertTrue(service.startupReport().migratedFromLegacy(), "Legacy schema 2 settings.dat must migrate");
        CompiliumConfigSnapshot snap = service.effective();
        assertEquals(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, snap.schemaVersion());
        assertEquals("AGGRESSIVE", snap.getString("general.profile"));
        assertEquals(240, snap.targetFps());
        for (String key : ConfigMigration.CORE_OPTIMIZATION_KEYS) {
            assertTrue(snap.getBoolean(key), "Expected upgraded default true for " + key);
        }
    }

    @Test
    void legacySchema2PartialExplicitFalseIsPreserved(@TempDir Path dir) throws Exception {
        Map<String, String> legacy = new LinkedHashMap<>();
        legacy.put("general.configVersion", "2");
        for (String key : ConfigMigration.CORE_OPTIMIZATION_KEYS) {
            legacy.put(key, "true");
        }
        // User explicitly disabled two toggles
        legacy.put("optimization.fontWidthCache", "false");
        legacy.put("optimization.entityNameTagNoAlloc", "false");
        Path dat = dir.resolve("compilium-settings.dat");
        writeRawSettingsDat(dat, 2, legacy);

        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        CompiliumConfigSnapshot snap = service.effective();
        assertFalse(snap.getBoolean("optimization.fontWidthCache"));
        assertFalse(snap.getBoolean("optimization.entityNameTagNoAlloc"));
        assertTrue(snap.getBoolean("optimization.skipEmptyParticleBuckets"));
        assertTrue(snap.getBoolean("optimization.entityCullingNoAlloc"));
    }

    @Test
    void currentSchema3ExplicitAllFalseIsPreservedAcrossRestarts(@TempDir Path dir) throws Exception {
        Map<String, String> v3 = new LinkedHashMap<>();
        v3.put("general.configVersion", String.valueOf(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION));
        for (String key : ConfigMigration.CORE_OPTIMIZATION_KEYS) {
            v3.put(key, "false");
        }
        Path dat = dir.resolve("compilium-settings.dat");
        writeRawSettingsDat(dat, CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, v3);

        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        assertFalse(service.startupReport().migratedFromLegacy());
        for (String key : ConfigMigration.CORE_OPTIMIZATION_KEYS) {
            assertFalse(service.effective().getBoolean(key), "Schema 3 explicit false must be preserved for " + key);
        }
    }

    @Test
    void partialLegacyDatInheritsTrueDefaultsForMissingOptimizationKeys(@TempDir Path dir) throws Exception {
        Map<String, String> partial = new LinkedHashMap<>();
        partial.put("general.configVersion", "2");
        partial.put("adaptive.targetFps", "144");
        Path dat = dir.resolve("compilium-settings.dat");
        writeRawSettingsDat(dat, 2, partial);

        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        CompiliumConfigSnapshot snap = service.effective();
        assertEquals(144, snap.targetFps());
        for (String key : ConfigMigration.CORE_OPTIMIZATION_KEYS) {
            assertTrue(snap.getBoolean(key), "Missing key must default to true: " + key);
        }
    }

    @Test
    void corruptEmptyAndTruncatedDatRecoverToSafeDefaults(@TempDir Path dir) throws Exception {
        byte[][] payloads = {
                new byte[0],
                "COMPILIUM-CONFIG-1\n".getBytes(StandardCharsets.UTF_8),
                "NOT-A-CONFIG\n99\ngarbage\n".getBytes(StandardCharsets.UTF_8),
                "COMPILIUM-CONFIG-1\nnotanint\n".getBytes(StandardCharsets.UTF_8),
                new byte[]{0x00, (byte) 0xFF, 0x13, 0x37, 0x42}
        };
        for (int i = 0; i < payloads.length; i++) {
            Path sub = dir.resolve("case-" + i);
            Files.createDirectories(sub);
            Files.write(sub.resolve("compilium-settings.dat"), payloads[i]);

            CompiliumConfigService service = CompiliumConfigService.openDirectory(sub);
            assertTrue(service.startupReport().corruptionDetected(), "Case " + i + " should be flagged corrupt");
            assertTrue(service.startupReport().recoveredFromBackup(), "Case " + i + " should recover to defaults");
            for (String key : ConfigMigration.CORE_OPTIMIZATION_KEYS) {
                assertTrue(service.effective().getBoolean(key), "Recovered defaults must keep true for " + key);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Workstream 1B: Chaos-Regime Outlier Lockout Fix
    // -------------------------------------------------------------------------

    @Test
    void camlUnlocksOutlierVetoUnderOscillatingTntChaosWhileVetoingTransientSpike() {
        CamlEngine engine = new CamlEngine(1000.0 / 240.0, 1);
        engine.setUseLearnedClassifier(false);
        CamlPrediction out = new CamlPrediction();

        // Warm up under calm village (180 entities, 5.5 ms)
        for (int i = 0; i < 40; i++) {
            assertTrue(engine.observeAndPredict(
                    5.5, 5.5, 0.4, 0.0, 0.18, 0.02, false, 0.40, 0.0, false, 0.0, out
            ));
        }
        assertFalse(out.isOutlier(), "Calm baseline must not be an outlier");

        // Single transient GC/chunk-gen spike under calm load -> MUST still be vetoed as outlier
        assertTrue(engine.observeAndPredict(
                90.0, 6.0, 20.0, 0.0, 0.18, 0.02, false, 0.45, 25.0, false, 0.0, out
        ));
        assertTrue(out.isOutlier(), "Single transient GC spike must still be vetoed as an outlier");

        // Now oscillate wildly during TNT chaos at 2,200 entities (entityNorm = 1.0)
        double[] chaosFrames = {95.0, 22.0, 65.0, 14.0, 48.0, 19.0, 55.0, 17.0, 72.0, 21.0};
        boolean unlocked = false;
        for (int i = 0; i < chaosFrames.length; i++) {
            double ft = chaosFrames[i];
            assertTrue(engine.observeAndPredict(
                    ft, 32.0, 22.0, 0.0, 1.0, 0.55, false, 0.55, 0.0, false, 0.0, out
            ));
            assertTrue(out.isValid());
            assertTrue(Double.isFinite(out.getPredictedTimeMs()));
            assertTrue(Double.isFinite(out.getConfidence()));
            if (i >= 2 && !out.isOutlier()) {
                unlocked = true;
            }
        }
        assertTrue(unlocked, "CAML must NOT stay trapped in outlier veto during sustained oscillating TNT chaos");
        assertEquals(WorkloadCategory.ENTITY_HEAVY, out.getCategory());
    }

    // -------------------------------------------------------------------------
    // Workstream 1C: ChunkReloadCoalescer Shader-Safety & Distance Cases
    // -------------------------------------------------------------------------

    @Test
    void chunkReloadCoalescerRespectsTimingDistanceAndShaderEpoch() {
        // (a) loadWorld -> immediate reload (10 ms) coalesced
        assertTrue(ChunkReloadCoalescer.shouldSkipReload(true, true, true, 1, 1, 10_000_000L));
        // (b) delayed server view-distance sync (800 ms, same distance 16) coalesced
        assertTrue(ChunkReloadCoalescer.shouldSkipReload(true, true, true, 1, 1, 800_000_000L));
        // (c) genuine render-distance change (16 -> 12) NOT coalesced
        assertFalse(ChunkReloadCoalescer.shouldSkipReload(true, true, false, 1, 1, 50_000_000L));
        // (d) shader-state / pipeline-epoch change within 50 ms NOT coalesced
        assertFalse(ChunkReloadCoalescer.shouldSkipReload(true, true, true, 2, 1, 50_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantReload(true, true, true, true, 50_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantViewDistanceReload(true, true, true, true, 50_000_000L));
        // (e) missing manager or different world NOT coalesced
        assertFalse(ChunkReloadCoalescer.shouldSkipReload(false, true, true, 1, 1, 10_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipReload(true, false, true, 1, 1, 10_000_000L));
        // (f) past wide 1500 ms window NOT coalesced
        assertFalse(ChunkReloadCoalescer.shouldSkipReload(true, true, true, 1, 1, 1_600_000_000L));
    }

    // -------------------------------------------------------------------------
    // Workstream 1D: Particle Telemetry Semantics (Attempts vs Admitted)
    // -------------------------------------------------------------------------

    @Test
    void particleTelemetryTracksBothAttemptsAndAdmittedUnderThrottling() {
        CosmeticParticleSettings.resetCounts();
        CosmeticParticleBudget budget = new CosmeticParticleBudget();

        int maxPerTick = 40;
        for (int i = 0; i < 120; i++) {
            CosmeticParticleSettings.recordTotalSpawn();
            boolean suppressed = budget.shouldSuppress(true, true, maxPerTick);
            CosmeticParticleSettings.record(suppressed);
            if (!suppressed) {
                CosmeticParticleSettings.recordTotalAdmitted();
            }
        }

        assertEquals(120L, CosmeticParticleSettings.totalSpawnAttempts());
        assertEquals(40L, CosmeticParticleSettings.totalAdmittedSpawns());
        CosmeticParticleSettings.Counts counts = CosmeticParticleSettings.counts();
        assertEquals(120L, counts.attempts());
        assertEquals(40L, counts.admitted());
        assertEquals(80L, counts.rejected());

        CosmeticParticleSettings.resetCounts();
        assertEquals(0L, CosmeticParticleSettings.totalSpawnAttempts());
        assertEquals(0L, CosmeticParticleSettings.totalAdmittedSpawns());
    }

    // -------------------------------------------------------------------------
    // Workstream 3: Concurrency & Lifecycle Reset Stability
    // -------------------------------------------------------------------------

    @Test
    void concurrentAccessAndRepeatedLifecycleTransitionsRemainConsistent() throws Exception {
        CosmeticParticleSettings.resetCounts();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < 4; t++) {
            final int id = t;
            futures.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < 2000; i++) {
                    CosmeticParticleSettings.recordTotalSpawn();
                    if ((i & 1) == 0) CosmeticParticleSettings.recordTotalAdmitted();
                    EntityDistanceOptimizer.setDistanceScale(0.5 + (id * 0.1));
                    double s = EntityDistanceOptimizer.distanceScale();
                    assertTrue(Double.isFinite(s) && s >= 0.25 && s <= 1.0);
                    ChunkReloadCoalescer.shouldSkipReload(true, true, true, i & 1, 1, 50_000_000L);
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdownNow();
        assertEquals(8000L, CosmeticParticleSettings.totalSpawnAttempts());
        assertEquals(4000L, CosmeticParticleSettings.totalAdmittedSpawns());

        // Repeated world-join -> dimension-change -> world-leave cycles
        CamlEngine engine = new CamlEngine(1000.0 / 240.0, 1);
        CamlPrediction out = new CamlPrediction();
        CamlStats stats = new CamlStats();
        for (int cycle = 0; cycle < 20; cycle++) {
            engine.onLifecycleEvent(CamlLifecycleEvent.WORLD_ENTER);
            for (int i = 0; i < 25; i++) {
                engine.observeAndPredict(6.0, 6.0, 0.5, 0.0, 0.2, 0.0, false, 0.4, 0.0, false, 0.0, out);
            }
            engine.onLifecycleEvent(CamlLifecycleEvent.DIMENSION_CHANGE);
            for (int i = 0; i < 15; i++) {
                engine.observeAndPredict(8.0, 7.5, 0.8, 0.0, 0.3, 0.0, false, 0.45, 0.0, true, 0.0, out);
            }
            engine.onLifecycleEvent(CamlLifecycleEvent.WORLD_EXIT);
            engine.fillStats(stats);
            assertEquals(0L, stats.getObservationCount());
        }
        EntityDistanceOptimizer.resetAll();
    }

    // -------------------------------------------------------------------------
    // Workstream 5: 50,000-Frame Client Soak Test
    // -------------------------------------------------------------------------

    @Test
    void fiftyThousandFrameClientCamlAndCaieSoakTest() {
        CamlEngine engine = new CamlEngine(1000.0 / 240.0, 1);
        engine.setUseLearnedClassifier(false);
        CamlPrediction out = new CamlPrediction();
        CamlStats stats = new CamlStats();
        Random rng = new Random(0xC091110L);

        AtomicInteger applies = new AtomicInteger();
        AtomicInteger rollbacks = new AtomicInteger();
        AdaptiveController.Action entityAction = new AdaptiveController.Action() {
            @Override public String id() { return "entity_distance_moderate"; }
            @Override public boolean permitted() { return true; }
            @Override public boolean apply() { applies.incrementAndGet(); return true; }
            @Override public void rollback() { rollbacks.incrementAndGet(); }
        };
        AdaptiveController controller = new AdaptiveController(
                List.of(entityAction), 1000.0 / 240.0, PerformanceProfile.AGGRESSIVE
        );
        controller.enableLivePolicy();

        long t = 1_000_000_000L;
        long step = 2_000_000_000L;
        int phase1EntityHeavy = 0;
        int phase3EntityHeavy = 0;
        int phase3Unlocked = 0;

        for (int frame = 0; frame < 50_000; frame++) {
            double ft, ewma, spread, entityNorm, particleNorm, heap, gc;
            boolean shader;
            if (frame < 10_000) {
                // Phase 1: Calm village
                ft = 5.0 + rng.nextDouble() * 1.2;
                ewma = 5.5;
                spread = 0.5;
                entityNorm = 0.18;
                particleNorm = 0.02;
                heap = 0.40;
                gc = 0.0;
                shader = false;
            } else if (frame < 20_000) {
                // Phase 2: Chunk-gen / autosave spikes
                boolean spike = (frame % 1500 == 0);
                ft = spike ? 85.0 : (5.5 + rng.nextDouble() * 1.5);
                ewma = 6.0;
                spread = spike ? 25.0 : 0.8;
                entityNorm = 0.20;
                particleNorm = 0.03;
                heap = 0.48;
                gc = spike ? 18.0 : 0.0;
                shader = false;
            } else if (frame < 30_000) {
                // Phase 3: TNT chaos (2,300 entities, 800 particles/s, oscillating 12-95 ms)
                ft = 12.0 + rng.nextDouble() * 83.0;
                ewma = 35.0;
                spread = 22.0;
                entityNorm = 1.0;
                particleNorm = 0.20;
                heap = 0.62;
                gc = (frame % 500 == 0) ? 12.0 : 0.0;
                shader = false;
            } else if (frame < 40_000) {
                // Phase 4: Active shaders GPU-bound
                ft = 16.5 + rng.nextDouble() * 3.0;
                ewma = 18.0;
                spread = 1.5;
                entityNorm = 0.12;
                particleNorm = 0.04;
                heap = 0.55;
                gc = 0.0;
                shader = true;
            } else {
                // Phase 5: Recovery + dimension switch + unload
                if (frame == 40_000) {
                    engine.onLifecycleEvent(CamlLifecycleEvent.DIMENSION_CHANGE);
                }
                ft = 5.2 + rng.nextDouble() * 1.0;
                ewma = 5.6;
                spread = 0.4;
                entityNorm = 0.15;
                particleNorm = 0.01;
                heap = 0.42;
                gc = 0.0;
                shader = false;
            }

            assertTrue(engine.observeAndPredict(
                    ft, ewma, spread, 0.0, entityNorm, particleNorm, false, heap, gc, shader, 0.0, out
            ));
            assertTrue(Double.isFinite(out.getPredictedTimeMs()), "NaN/Inf predictedTimeMs at frame " + frame);
            assertTrue(Double.isFinite(out.getConfidence()), "NaN/Inf confidence at frame " + frame);
            assertTrue(Double.isFinite(out.getPredictedPressureRatio()), "NaN/Inf pressureRatio at frame " + frame);

            if (frame < 10_000 && out.getCategory() == WorkloadCategory.ENTITY_HEAVY) {
                phase1EntityHeavy++;
            }
            if (frame >= 20_000 && frame < 30_000) {
                if (out.getCategory() == WorkloadCategory.ENTITY_HEAVY) phase3EntityHeavy++;
                if (!out.isOutlier()) phase3Unlocked++;
            }

            // Sample CAIE controller periodically (every 200 frames ~ 1 window)
            if (frame % 200 == 0) {
                boolean p = particleNorm >= 0.15;
                boolean e = entityNorm >= 0.5;
                String bucket = (p ? "p1" : "p0") + "_" + (e ? "e1" : "e0") + "_" + (shader ? "s1" : "s0");
                controller.tick(new AdaptiveController.Window(bucket, ewma, 120, t, t + step, false, gc > 0, false, false), t + step);
                t += step;
            }
        }

        assertEquals(0, phase1EntityHeavy, "Calm village must never classify as ENTITY_HEAVY");
        assertTrue(phase3EntityHeavy > 9500, "TNT chaos must classify as ENTITY_HEAVY, got " + phase3EntityHeavy);
        assertTrue(phase3Unlocked > 9000, "TNT chaos must remain unlocked from outlier veto, got " + phase3Unlocked);

        // Confirm Phase 4 shader workload triggers GPU pressure signal via WorkloadClassifier
        WorkloadClassifier.Result gpuRes = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 18.0, 1000.0 / 240.0, 0.02, 16.0, true, false, false,
                0, 12.0, 120.0, 0.55, 0L, true, null
        ));
        assertEquals(WorkloadClassifier.Kind.GPU_PRESSURE_SUSPECTED, gpuRes.kind());

        engine.onLifecycleEvent(CamlLifecycleEvent.WORLD_EXIT);
        engine.fillStats(stats);
        assertEquals(0L, stats.getObservationCount(), "WORLD_EXIT must reset observations");
    }

    // -------------------------------------------------------------------------
    // Workstream 5: 10,000-Tick Server Watchdog + ServerCamlPredictor Soak Test
    // -------------------------------------------------------------------------

    @Test
    void tenThousandTickServerWatchdogAndCamlSoakTest() {
        ServerCamlPredictor predictor = new ServerCamlPredictor(40.0, 0.90, 1);
        CamlPrediction out = new CamlPrediction();
        AtomicReference<Double> heap = new AtomicReference<>(0.45);
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.10, 1, heap::get);
        ServerCaieEngine engine = new ServerCaieEngine(observer);
        engine.configure(true, true, 40.0, 60, 60, 0.85, 40, 20);
        engine.start();

        Random rng = new Random(0x5E2030L);
        int sustainedCount = 0;
        for (int tick = 0; tick < 10_000; tick++) {
            double mspt;
            double ewma;
            boolean spike = false;
            if (tick < 3000) {
                spike = (tick > 100 && tick % 500 == 0);
                mspt = spike ? 180.0 : (15.0 + rng.nextDouble() * 10.0);
                ewma = 20.0;
                heap.set(0.45);
            } else if (tick < 5000) {
                mspt = 950.0;
                ewma = 500.0;
                heap.set(0.75);
            } else if (tick < 7000) {
                mspt = 18.0 + rng.nextDouble() * 6.0;
                ewma = 21.0;
                heap.set(0.50);
            } else {
                mspt = 22.0 + rng.nextDouble() * 8.0;
                ewma = 26.0;
                heap.set(0.90);
            }

            assertTrue(predictor.observeAndPredictTick(mspt, ewma, spike ? 40.0 : 2.0, 0.2, 0.1, heap.get(), out));
            assertTrue(Double.isFinite(out.getPredictedTimeMs()));
            assertTrue(Double.isFinite(out.getConfidence()));
            if (spike) {
                assertTrue(out.getConfidence() >= 0.35, "Confidence collapsed on transient spike at tick " + tick);
                assertNotEquals(WorkloadCategory.SERVER_TICK_BOUND, out.getCategory(),
                        "False SERVER_TICK_BOUND under <30ms EWMA at tick " + tick);
            }

            ServerAdvisory advisory = new ServerAdvisory(
                    out.isValid(), out.isInWarmup(), out.isOutlier(),
                    out.isSustainedOverload(), out.isTransientSpike(),
                    out.getPredictedTimeMs(), out.getPredictedPressureRatio(),
                    out.getDeltaTrendMs(), out.getConfidence(),
                    out.getCategory().name(), out.getCategoryConfidence()
            );
            ServerWorkloadState st = engine.onTick(mspt, advisory);
            if (st == ServerWorkloadState.SUSTAINED_PRESSURE) {
                sustainedCount++;
            }
        }
        assertTrue(sustainedCount > 0, "Sustained 950ms TNT overload must trigger SUSTAINED_PRESSURE");
        engine.stop();
        assertEquals(ServerWorkloadState.STOPPED, engine.snapshot().state());
    }

    // -------------------------------------------------------------------------
    // Workstream 5: Persistence Fuzz Test
    // -------------------------------------------------------------------------

    @Test
    void persistenceFuzzHandlesGarbageExtremeValuesAndFutureVersions(@TempDir Path dir) throws Exception {
        Random rng = new Random(0xF022110L);
        for (int i = 0; i < 40; i++) {
            Path sub = dir.resolve("fuzz-" + i);
            Files.createDirectories(sub);
            byte[] buf = new byte[rng.nextInt(512)];
            rng.nextBytes(buf);
            Files.write(sub.resolve("compilium-settings.dat"), buf);
            CompiliumConfigService svc = CompiliumConfigService.openDirectory(sub);
            assertNotNull(svc.effective());
        }

        // Future schema version left untouched by ConfigMigration
        Map<String, Object> future = new LinkedHashMap<>();
        future.put(ConfigMigration.VERSION_KEY, 99);
        future.put("future.flag", "keep");
        var res = ConfigMigration.migrate(future);
        assertFalse(res.changed());
        assertEquals(99, res.toVersion());
        assertEquals("keep", res.migratedConfig().get("future.flag"));

        // NaN / Infinity / extreme out-of-range values rejected cleanly by schema validator
        Map<String, Object> bad = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        bad.put("rendering.entityScale", Double.NaN);
        assertThrows(CompiliumConfigSchema.ValidationException.class, () -> CompiliumConfigSchema.validate(bad));
        bad.put("rendering.entityScale", Double.POSITIVE_INFINITY);
        assertThrows(CompiliumConfigSchema.ValidationException.class, () -> CompiliumConfigSchema.validate(bad));
        bad.put("rendering.entityScale", 999.0);
        assertThrows(CompiliumConfigSchema.ValidationException.class, () -> CompiliumConfigSchema.validate(bad));
    }

    private static void writeRawSettingsDat(Path path, int schemaVersion, Map<String, String> values) throws Exception {
        StringBuilder out = new StringBuilder("COMPILIUM-CONFIG-1\n").append(schemaVersion).append('\n');
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        new TreeMap<>(values).forEach((k, v) -> out
                .append(encoder.encodeToString(k.getBytes(StandardCharsets.UTF_8))).append('=')
                .append(encoder.encodeToString(v.getBytes(StandardCharsets.UTF_8))).append('\n'));
        Files.writeString(path, out.toString(), StandardCharsets.UTF_8);
    }
}
