package com.soumyajit.compilium.config;

import com.soumyajit.compilium.client.CosmeticParticleSettings;
import com.soumyajit.compilium.compatibility.FeatureCompatibilityRegistry;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityShadowOptimizer;
import com.soumyajit.compilium.optimization.ParticleRenderOptimizer;
import com.soumyajit.compilium.optimization.TextureAnimationThrottler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class CompiliumConfigServiceIntegrationTest {

    private static final class InMemoryFailingStore implements ConfigTransactions.Store {
        private volatile ConfigTransactions.Snapshot data = CompiliumConfigSnapshot.defaults().toTransactionSnapshot();
        private volatile boolean failWrites;
        private volatile boolean failReads;

        @Override
        public ConfigTransactions.Snapshot read() throws IOException {
            if (failReads) throw new IOException("simulated read failure");
            return data;
        }

        @Override
        public void write(ConfigTransactions.Snapshot value) throws IOException {
            if (failWrites) throw new IOException("simulated disk write failure");
            data = value;
        }
    }

    @AfterEach
    void cleanup() {
        CompiliumConfigService.resetGlobalForTesting();
        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(false);
        EntityDistanceOptimizer.resetAll();
        EntityDistanceOptimizer.setFeatureEnabled(false);
        EntityDistanceOptimizer.setExemptions(List.of());
        BlockEntityDistanceOptimizer.setExemptions(List.of());
        EntityShadowOptimizer.setManualDisabled(false);
        TextureAnimationThrottler.setManualDisabled(false);
    }

    @Test
    void successfulCommitPersistsAndPublishesToProductionConsumers(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        service.addListener((eff, com) -> {
            ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(eff.skipEmptyParticleBuckets());
            EntityDistanceOptimizer.setExemptions(eff.entityDistanceExemptions());
            CosmeticParticleSettings.refresh(eff);
            EntityShadowOptimizer.setManualDisabled(!eff.entityShadowsEnabled());
        });

        var session = service.beginEdit();
        session.set("optimization.skipEmptyParticleBuckets", true);
        session.set("rendering.entityDistanceExemptions", List.of("minecraft:player", "create:*"));
        session.set("rendering.cosmeticParticleBudget", 256);
        session.set("extras.entityShadowsEnabled", false);
        assertTrue(session.isDirty());

        // Before apply, production consumers still see previous defaults
        assertFalse(ParticleRenderOptimizer.isSkipEmptyBucketsEnabled());
        assertFalse(EntityShadowOptimizer.isManualDisabled());

        CompiliumConfigService.CommitResult result = session.apply();
        assertEquals(1L, result.revision());
        assertTrue(result.pendingRestartKeys().isEmpty());

        assertTrue(ParticleRenderOptimizer.isSkipEmptyBucketsEnabled());
        assertEquals(List.of("minecraft:player", "create:*"), service.committed().entityDistanceExemptions());
        assertEquals(256, CosmeticParticleSettings.budget);
        assertTrue(EntityShadowOptimizer.isManualDisabled());
    }

    @Test
    void failedWritePreservesPreviousConfigurationAndConsumers(@TempDir Path dir) throws Exception {
        InMemoryFailingStore store = new InMemoryFailingStore();
        CompiliumConfigService service = CompiliumConfigService.withStore(store);
        AtomicReference<CompiliumConfigSnapshot> observed = new AtomicReference<>(service.effective());
        service.addListener((eff, com) -> {
            observed.set(eff);
            ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(eff.skipEmptyParticleBuckets());
        });

        // Regression for Dev.17 unsafe publication: staging + failed write must NOT mutate live consumers.
        var session = service.beginEdit();
        session.set("optimization.skipEmptyParticleBuckets", false);
        session.set("adaptive.targetFps", 90);
        session.set("general.profile", "PERFORMANCE");
        store.failWrites = true;

        assertThrows(IOException.class, session::apply);
        assertTrue(service.committed().skipEmptyParticleBuckets());
        assertTrue(service.effective().skipEmptyParticleBuckets());
        assertEquals(60, service.effective().targetFps());
        assertFalse(ParticleRenderOptimizer.isSkipEmptyBucketsEnabled());
        assertEquals(0L, observed.get().revision());
    }

    @Test
    void concurrentReadersNeverObservePartialSnapshots(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        AtomicBoolean stop = new AtomicBoolean(false);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch started = new CountDownLatch(3);

        List<Future<?>> readers = new ArrayList<>();
        for (int r = 0; r < 3; r++) {
            readers.add(pool.submit(() -> {
                started.countDown();
                while (!stop.get()) {
                    CompiliumConfigSnapshot snap = service.effective();
                    PerformanceProfile p = PerformanceProfile.valueOf(snap.performanceProfile());
                    if (p != PerformanceProfile.CUSTOM && p.targetFps() > 0) {
                        assertEquals(p.targetFps(), snap.targetFps(),
                                "Observed torn snapshot: profile=" + p + " targetFps=" + snap.targetFps());
                    }
                    assertEquals(snap.skipEmptyParticleBuckets(), snap.entityCullingNoAlloc());
                }
            }));
        }

        started.await();
        for (int i = 0; i < 20; i++) {
            var session = service.beginEdit();
            boolean flag = (i % 2 == 0);
            PerformanceProfile prof = flag ? PerformanceProfile.PERFORMANCE : PerformanceProfile.BALANCED;
            session.set("general.profile", prof.name());
            session.set("adaptive.targetFps", prof.targetFps());
            session.set("optimization.skipEmptyParticleBuckets", flag);
            session.set("optimization.entityCullingNoAlloc", flag);
            session.apply();
        }
        stop.set(true);
        for (Future<?> f : readers) {
            f.get();
        }
        pool.shutdownNow();
    }

    @Test
    void staleSessionAndExternalModificationAreRejected(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        var s1 = service.beginEdit();
        var s2 = service.beginEdit();

        s1.set("optimization.fontWidthCache", false);
        s1.apply();

        s2.set("optimization.fontWidthCache", true);
        assertThrows(ConfigTransactions.ConflictException.class, s2::apply);

        // External file modification
        var s3 = service.beginEdit();
        s3.set("optimization.entityNameTagNoAlloc", false);
        Path settingsFile = dir.resolve(CompiliumConfigService.SETTINGS_FILE_NAME);
        ConfigTransactions.AtomicFileStore external = new ConfigTransactions.AtomicFileStore(settingsFile);
        var extSnap = service.committed();
        var extMap = new java.util.LinkedHashMap<>(extSnap.asMap());
        extMap.put("optimization.particleProviderCache", false);
        external.write(CompiliumConfigSnapshot.validated(2, 99, extMap, extSnap.unknownFields()).toTransactionSnapshot());

        assertThrows(ConfigTransactions.ConflictException.class, s3::apply);
    }

    @Test
    void cancelResetAndRestoreDefaultsBehaveSafely(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        var setup = service.beginEdit();
        setup.set("optimization.skipEmptyParticleBuckets", false);
        setup.apply();

        var edit = service.beginEdit();
        edit.set("optimization.skipEmptyParticleBuckets", true);
        assertTrue(edit.isDirty());
        edit.resetEdits();
        assertFalse(edit.isDirty());
        assertFalse(edit.getBoolean("optimization.skipEmptyParticleBuckets"));

        edit.stageDefaults();
        assertTrue(edit.isDirty());
        assertTrue(edit.getBoolean("optimization.skipEmptyParticleBuckets"));
        // Committed snapshot is untouched until apply
        assertFalse(service.committed().skipEmptyParticleBuckets());

        edit.cancel();
        assertThrows(IllegalStateException.class, () -> edit.set("optimization.skipEmptyParticleBuckets", false));
        assertThrows(IllegalStateException.class, edit::apply);
    }

    @Test
    void legacyTomlMigrationPreservesValuesCreatesBackupAndIsIdempotent(@TempDir Path dir) throws Exception {
        Path toml = dir.resolve(CompiliumConfigService.LEGACY_TOML_FILE_NAME);
        String legacyToml = """
                [general]
                    configVersion = 1
                    developmentDiagnostics = true
                    profile = "PERFORMANCE"
                    overlay = true
                    customUnknownFlag = "keep-me"
                [optimization]
                    skipEmptyParticleBuckets = true
                    fontWidthCache = true
                [adaptive]
                    enabled = true
                    targetFps = 90
                    allowAmbientParticles = true
                [rendering]
                    entityDistanceExemptions = ["minecraft:player", "minecraft:villager"]
                    blockEntityDistanceCap = 48
                [protected]
                    entityDistance = true
                """;
        Files.writeString(toml, legacyToml, StandardCharsets.UTF_8);

        CompiliumConfigService first = CompiliumConfigService.openDirectory(dir);
        assertTrue(first.startupReport().migratedFromLegacy());
        CompiliumConfigSnapshot snap = first.committed();
        assertEquals(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, snap.schemaVersion());
        assertEquals("PERFORMANCE", snap.performanceProfile());
        assertEquals(90, snap.targetFps());
        assertTrue(snap.developmentDiagnostics());
        assertTrue(snap.overlayEnabled());
        assertTrue(snap.skipEmptyParticleBuckets());
        assertTrue(snap.fontWidthCache());
        assertTrue(snap.adaptiveEnabled());
        assertTrue(snap.allowAdaptiveParticles());
        assertTrue(snap.protectEntityDistance());
        assertEquals(48, snap.blockEntityRenderCap());
        assertEquals(List.of("minecraft:player", "minecraft:villager"), snap.entityDistanceExemptions());
        assertEquals("keep-me", snap.unknownFields().get("general.customUnknownFlag"));

        // Backup created before migration
        long bakCount = Files.list(dir).filter(p -> p.getFileName().toString().contains(".pre-forge-")).count();
        assertEquals(1, bakCount);

        // Re-opening is idempotent and preserves values across restart
        CompiliumConfigService second = CompiliumConfigService.openDirectory(dir);
        assertFalse(second.startupReport().migratedFromLegacy());
        assertEquals(snap.asMap(), second.committed().asMap());
    }

    @Test
    void corruptionRecoveryFromBackupAndDoubleCorruptionFailure(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        var s1 = service.beginEdit();
        s1.set("optimization.skipEmptyParticleBuckets", false);
        s1.apply();
        var s2 = service.beginEdit();
        s2.set("optimization.fontWidthCache", false);
        s2.apply();

        Path settings = dir.resolve(CompiliumConfigService.SETTINGS_FILE_NAME);
        Files.writeString(settings, "CORRUPTED_BYTES", StandardCharsets.UTF_8);

        CompiliumConfigService recovered = CompiliumConfigService.openDirectory(dir);
        assertTrue(recovered.startupReport().recoveredFromBackup());
        assertFalse(recovered.committed().skipEmptyParticleBuckets());

        // Corrupt both primary and backup -> explicit failure without silent overwrite
        Files.writeString(settings, "BROKEN_PRIMARY", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(CompiliumConfigService.SETTINGS_FILE_NAME + ".bak"), "BROKEN_BAK", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> CompiliumConfigService.openDirectory(dir));
    }

    @Test
    void immutableCollectionsAndValidationConstraints(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        var s = service.beginEdit();
        s.set("rendering.entityDistanceExemptions", List.of("minecraft:player"));
        s.apply();

        CompiliumConfigSnapshot snap = service.committed();
        assertThrows(UnsupportedOperationException.class, () -> snap.entityDistanceExemptions().add("minecraft:cow"));
        assertThrows(UnsupportedOperationException.class, () -> snap.asMap().put("foo", "bar"));
        assertThrows(UnsupportedOperationException.class, () -> snap.unknownFields().put("foo", "bar"));

        // Invalid exemption syntax rejected before write
        var bad = service.beginEdit();
        bad.set("rendering.entityDistanceExemptions", List.of("not a valid id"));
        assertThrows(CompiliumConfigSchema.ValidationException.class, bad::apply);

        // Cross-setting constraint: minAdaptiveParticleBudget > cosmeticParticleBudget when limit enabled
        var crossBad = service.beginEdit();
        crossBad.set("rendering.limitCosmeticParticles", true);
        crossBad.set("rendering.cosmeticParticleBudget", 32);
        crossBad.set("adaptive.minimumAmbientParticleBudget", 64);
        assertThrows(CompiliumConfigSchema.ValidationException.class, crossBad::apply);
    }

    @Test
    void restartRequiredSettingsPreserveEffectiveStateUntilRestart(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        assertTrue(service.effective().allowExploration());

        var edit = service.beginEdit();
        edit.set("adaptive.allowExploration", false);
        edit.set("optimization.skipEmptyParticleBuckets", true);
        CompiliumConfigService.CommitResult result = edit.apply();

        assertFalse(result.committed().allowExploration());
        assertTrue(result.effective().allowExploration(), "Restart-required setting must not mutate live effective state");
        assertTrue(result.effective().skipEmptyParticleBuckets(), "Live setting must apply immediately");
        assertTrue(result.pendingRestartKeys().contains("adaptive.allowExploration"));

        // After restart, committed value becomes effective
        CompiliumConfigService restarted = CompiliumConfigService.openDirectory(dir);
        assertFalse(restarted.effective().allowExploration());
        assertTrue(restarted.pendingRestartKeys().isEmpty());
    }

    @Test
    void runtimeApplicationFailureTriggersRollbackAndRecoveryLock() throws Exception {
        InMemoryFailingStore store = new InMemoryFailingStore();
        CompiliumConfigService service = CompiliumConfigService.withStore(store);
        AtomicBoolean failFirst = new AtomicBoolean(true);
        service.addListener((eff, com) -> {
            if (!eff.skipEmptyParticleBuckets() && failFirst.getAndSet(false)) {
                throw new IllegalStateException("simulated runtime hook failure");
            }
        });

        var edit = service.beginEdit();
        edit.set("optimization.skipEmptyParticleBuckets", false);
        ConfigTransactions.ApplyException ex = assertThrows(ConfigTransactions.ApplyException.class, edit::apply);
        assertFalse(ex.recoveryRequired());
        assertTrue(service.committed().skipEmptyParticleBuckets());
        assertTrue(service.effective().skipEmptyParticleBuckets());

        // If rollback also fails, recoveryRequired locks further edits
        InMemoryFailingStore store2 = new InMemoryFailingStore();
        CompiliumConfigService service2 = CompiliumConfigService.withStore(store2);
        service2.addListener((eff, com) -> {
            throw new IllegalStateException("always fails");
        });
        var edit2 = service2.beginEdit();
        edit2.set("optimization.skipEmptyParticleBuckets", false);
        ConfigTransactions.ApplyException ex2 = assertThrows(ConfigTransactions.ApplyException.class, edit2::apply);
        assertTrue(ex2.recoveryRequired());
        assertTrue(service2.recoveryRequired());
        assertThrows(IllegalStateException.class, service2::beginEdit);
    }

    @Test
    void compatibilityRestrictionsReflectOculusShaderState(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        var edit = service.beginEdit();
        edit.set("adaptive.allowSectionDistance", true);
        edit.apply();

        var env = new ModCompatibility.EnvironmentSnapshot(
                true, true, true, true, true, ModCompatibility.OculusState.SHADERS_ENABLED);
        var status = FeatureCompatibilityRegistry.evaluate(
                "section_distance",
                service.effective().allowAdaptiveSectionDistance(),
                false,
                service.effective().protectSectionDistance(),
                true,
                true,
                ModCompatibility.OculusState.SHADERS_ENABLED,
                env
        );
        assertFalse(status.effective());
        assertNotEquals("permitted", status.disableReason());
    }

    @Test
    void listenerFailurePreservesRevisionAndDoesNotExposeSpeculativeSnapshot() throws Exception {
        InMemoryFailingStore store = new InMemoryFailingStore();
        CompiliumConfigService service = CompiliumConfigService.withStore(store);
        long initialRev = service.committed().revision();
        AtomicBoolean sawSpeculativeInService = new AtomicBoolean(false);
        AtomicBoolean failFirst = new AtomicBoolean(true);

        service.addListener((eff, com) -> {
            // While listener runs, service.effective()/committed() must still reflect the last published state.
            if (!service.effective().skipEmptyParticleBuckets()) {
                sawSpeculativeInService.set(true);
            }
            if (!eff.skipEmptyParticleBuckets() && failFirst.getAndSet(false)) {
                throw new IllegalStateException("listener boom");
            }
        });

        var edit = service.beginEdit();
        edit.set("optimization.skipEmptyParticleBuckets", false);
        assertThrows(ConfigTransactions.ApplyException.class, edit::apply);
        assertFalse(sawSpeculativeInService.get(), "Speculative snapshot must not be visible before all listeners succeed");
        assertEquals(initialRev, service.committed().revision(), "Rollback must preserve revision number");
        assertTrue(service.effective().skipEmptyParticleBuckets());

        // Subsequent valid edit should succeed cleanly without revision desync.
        var edit2 = service.beginEdit();
        edit2.set("optimization.skipEmptyParticleBuckets", false);
        var result = edit2.apply();
        assertEquals(initialRev + 1, result.revision());
        assertFalse(service.effective().skipEmptyParticleBuckets());
    }

    @Test
    void backupRecoverySetsCorruptionDetectedAndRejectsSchemaInvalidBackup(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        var edit1 = service.beginEdit();
        edit1.set("adaptive.targetFps", 120);
        edit1.set("general.profile", "CUSTOM");
        edit1.apply();
        var edit2 = service.beginEdit();
        edit2.set("optimization.skipEmptyParticleBuckets", false);
        edit2.apply();

        Path settings = dir.resolve(CompiliumConfigService.SETTINGS_FILE_NAME);
        Files.writeString(settings, "CORRUPT", StandardCharsets.UTF_8);

        CompiliumConfigService recovered = CompiliumConfigService.openDirectory(dir);
        assertTrue(recovered.startupReport().recoveredFromBackup());
        assertTrue(recovered.startupReport().corruptionDetected());
        assertEquals(120, recovered.committed().targetFps());
        try (var paths = Files.list(dir)) {
            assertTrue(paths.filter(p -> p.getFileName().toString().contains(".dat.pre-forge-"))
                    .anyMatch(p -> {
                        try { return Files.readString(p).equals("CORRUPT"); }
                        catch (IOException e) { return false; }
                    }));
        }

        // If backup is wire-valid but schema-invalid, primary must NOT be overwritten by invalid backup.
        Path backup = dir.resolve(CompiliumConfigService.SETTINGS_FILE_NAME + ".bak");
        var badSnap = new ConfigTransactions.Snapshot(
                CompiliumConfigSchema.CURRENT_SCHEMA_VERSION,
                java.util.Map.of("adaptive.targetFps", "99999")
        );
        var badStore = new ConfigTransactions.AtomicFileStore(backup);
        badStore.write(badSnap);
        Files.writeString(settings, "CORRUPT_AGAIN", StandardCharsets.UTF_8);

        assertThrows(IOException.class, () -> CompiliumConfigService.openDirectory(dir));
        assertEquals("CORRUPT_AGAIN", Files.readString(settings, StandardCharsets.UTF_8));
    }

    @Test
    void legacyTomlWithMismatchedProfileAndTargetFpsPreservesSettingsAsCustom(@TempDir Path dir) throws Exception {
        Path toml = dir.resolve(CompiliumConfigService.LEGACY_TOML_FILE_NAME);
        Files.writeString(toml, """
                [general]
                profile = "BALANCED"
                [adaptive]
                targetFps = 144
                [optimization]
                fontWidthCache = true
                """, StandardCharsets.UTF_8);

        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        assertTrue(service.startupReport().migratedFromLegacy());
        assertEquals(144, service.committed().targetFps());
        assertEquals("CUSTOM", service.committed().performanceProfile());
        assertTrue(service.committed().fontWidthCache());
    }
    @Test
    void invalidLegacyFieldDoesNotDiscardUnrelatedPreferences(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(CompiliumConfigService.LEGACY_TOML_FILE_NAME), "[optimization]\nskipEmptyParticleBuckets = true\n[adaptive]\ntargetFps = 999\n", StandardCharsets.UTF_8);
        var service = CompiliumConfigService.openDirectory(dir);
        assertTrue(service.committed().skipEmptyParticleBuckets());
        assertNotEquals(999, service.committed().targetFps());
        assertTrue(service.startupReport().errorMessage().contains("adaptive.targetFps"));
        assertTrue(CompiliumConfigService.openDirectory(dir).committed().skipEmptyParticleBuckets());
    }

    @Test
    void legacyConflictsRepairOnlyAffectedValuesAndReopen(@TempDir Path dir) throws Exception {
        Path legacy = dir.resolve(CompiliumConfigService.LEGACY_TOML_FILE_NAME);
        String original = "[general]\nprofile = \"BALANCED\"\n[adaptive]\ntargetFps = 144\nminimumAmbientParticleBudget = 90\n[rendering]\nlimitCosmeticParticles = true\ncosmeticParticleBudget = 20\n[optimization]\nfontWidthCache = true\n";
        Files.writeString(legacy, original, StandardCharsets.UTF_8);
        var service = CompiliumConfigService.openDirectory(dir);
        assertEquals("CUSTOM", service.committed().performanceProfile());
        assertEquals(144, service.committed().targetFps());
        assertEquals(20, service.committed().getInt("adaptive.minimumAmbientParticleBudget"));
        assertEquals(20, service.committed().getInt("rendering.cosmeticParticleBudget"));
        assertTrue(service.committed().fontWidthCache());
        assertTrue(service.startupReport().errorMessage().contains("general.profile"));
        assertTrue(service.startupReport().errorMessage().contains("adaptive.minimumAmbientParticleBudget"));
        assertEquals(original, Files.readString(legacy));
        var reopened = CompiliumConfigService.openDirectory(dir);
        assertEquals(service.committed().asMap(), reopened.committed().asMap());
        assertFalse(reopened.startupReport().migratedFromLegacy());
    }
}
