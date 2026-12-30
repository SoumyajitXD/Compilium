package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.ConfigMigration;
import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

final class AdaptiveLifecycleSafetyTest {
    private static final long SECOND = 1_000_000_000L;

    private static AdaptiveController.Window w(String ctx, double ms, long end) {
        return new AdaptiveController.Window(ctx, ms, 120, end - SECOND, end, false, false, false, false);
    }

    private static void feed(AdaptiveController c, String ctx, double ms, long startSec, int count) {
        for (int i = 0; i < count; i++) {
            long end = (startSec + i) * SECOND;
            c.tick(w(ctx, ms, end), end);
        }
    }

    @Test
    void failedPartialApplyRetainsOwnershipAndBlocksUntilRecovery() {
        class Broken implements AdaptiveController.Action {
            boolean changed, failRollback = true;
            int applications;
            public String id() { return "broken"; }
            public boolean permitted() { return true; }
            public boolean apply() { applications++; changed = true; throw new IllegalStateException("partial"); }
            public void rollback() { if (failRollback) throw new IllegalStateException("restore"); changed = false; }
        }
        Broken a = new Broken();
        AdaptiveController c = new AdaptiveController(a, 16);
        feed(c, "ctx", 30, 1, 3);
        assertEquals(AdaptiveController.State.DEGRADED, c.state());
        assertNotNull(c.ownershipTokenFor("broken"));
        assertTrue(a.changed);
        feed(c, "ctx", 30, 40, 4);
        assertEquals(1, a.applications);
        assertFalse(c.retryRollback(50 * SECOND));
        assertNotNull(c.ownershipTokenFor("broken"));
        a.failRollback = false;
        assertTrue(c.retryRollback(51 * SECOND));
        assertFalse(a.changed);
        assertNull(c.ownershipTokenFor("broken"));
    }

    @Test
    void repeatedDisableRetriesFailedReversalWithoutLosingOwnership() {
        class Broken implements AdaptiveController.Action {
            int attempts;
            boolean changed;
            public String id() { return "retry"; }
            public boolean permitted() { return true; }
            public boolean apply() { changed = true; return true; }
            public void rollback() {
                if (++attempts < 3) throw new IllegalStateException("temporary failure");
                changed = false;
            }
        }
        Broken action = new Broken();
        AdaptiveController controller = new AdaptiveController(action, 16);
        feed(controller, "ctx", 30, 1, 3);
        controller.disable(4 * SECOND);
        assertEquals(AdaptiveController.State.DEGRADED, controller.state());
        var token = controller.ownershipTokenFor("retry");
        assertNotNull(token);
        controller.disable(5 * SECOND);
        assertEquals(token, controller.ownershipTokenFor("retry"));
        assertTrue(action.changed);
        controller.disable(6 * SECOND);
        assertNull(controller.ownershipTokenFor("retry"));
        assertFalse(action.changed);
        assertEquals(AdaptiveController.State.COOLDOWN, controller.state());
    }

    @Test
    void partialProductionActionMutationIsReverted() {
        class Runtime implements EntityShadowAdaptiveAction.Runtime {
            boolean disabled;
            public boolean authorized() { return true; }
            public boolean compatible() { return true; }
            public boolean entityPressure() { return true; }
            public boolean shadowsEnabledInOptions() { return true; }
            public boolean isTemporaryShadowsDisabled() { return disabled; }
            public void setTemporaryShadowsDisabled(boolean value) {
                disabled = value;
                if (value) throw new IllegalStateException("after mutation");
            }
        }
        Runtime runtime = new Runtime();
        AdaptiveController c = new AdaptiveController(new EntityShadowAdaptiveAction(runtime), 16);
        feed(c, "ctx", 30, 1, 3);
        assertFalse(runtime.disabled);
        assertTrue(c.activeActionIds().isEmpty());
        assertEquals(AdaptiveController.State.COOLDOWN, c.state());
    }

    @Test
    void failedRollbackDuringLifecycleTransitionRemainsRecoverable() {
        class Broken implements AdaptiveController.Action {
            boolean changed, failRollback = true;
            public String id() { return "broken"; }
            public boolean permitted() { return true; }
            public boolean apply() { changed = true; return true; }
            public void rollback() { if (failRollback) throw new IllegalStateException("restore"); changed = false; }
        }
        Broken a = new Broken();
        AdaptiveController c = new AdaptiveController(a, 16);
        feed(c, "ctx", 30, 1, 3);
        c.resetForLifecycleTransition(4 * SECOND, "world changed");
        assertEquals(AdaptiveController.State.DEGRADED, c.state());
        assertEquals(List.of("broken"), c.activeActionIds());
        a.failRollback = false;
        assertTrue(c.retryRollback(5 * SECOND));
        assertFalse(a.changed);
    }

    @Test
    void stackedActionsRollbackInLifoOrderWithOwnershipTokens() {
        List<String> rollbackOrder = new ArrayList<>();
        AdaptiveController.Action first = new AdaptiveController.Action() {
            boolean active;
            public String id() { return "first"; }
            public String conflictGroup() { return "g1"; }
            public double qualityCost() { return 0.15; }
            public boolean permitted() { return true; }
            public boolean apply() { active = true; return true; }
            public void rollback() { if (active) { rollbackOrder.add("first"); active = false; } }
        };
        AdaptiveController.Action second = new AdaptiveController.Action() {
            boolean active;
            public String id() { return "second"; }
            public String conflictGroup() { return "g2"; }
            public double qualityCost() { return 0.15; }
            public boolean permitted() { return true; }
            public boolean apply() { active = true; return true; }
            public void rollback() { if (active) { rollbackOrder.add("second"); active = false; } }
        };

        AdaptiveController controller = new AdaptiveController(List.of(first, second), 16.0, PerformanceProfile.BALANCED);
        feed(controller, "heavy", 28.0, 1, 3);
        assertEquals(AdaptiveController.State.APPLIED, controller.state());
        assertEquals(1L, controller.ownershipTokenFor("first").generation());

        feed(controller, "heavy", 22.0, 7, 3);
        assertEquals(AdaptiveController.State.RETAINED, controller.state());

        feed(controller, "heavy", 22.0, 12, 3);
        assertEquals(2, controller.activeActionIds().size());
        assertEquals(2L, controller.ownershipTokenFor("second").generation());
        assertEquals(2, controller.activeOwnershipTokens().size());

        controller.resetForLifecycleTransition(16 * SECOND, "resource reload");
        assertEquals(List.of("second", "first"), rollbackOrder);
        assertTrue(controller.activeOwnershipTokens().isEmpty());
        assertEquals("resource reload", controller.lastRollbackReason());
    }

    @Test
    void rollbackPreservesSubsequentUserEditsAcrossAdaptiveActions() {
        class ShadowRuntime implements EntityShadowAdaptiveAction.Runtime {
            boolean userEnabled = true;
            boolean tempDisabled = false;
            public boolean authorized() { return true; }
            public boolean compatible() { return true; }
            public boolean entityPressure() { return true; }
            public boolean shadowsEnabledInOptions() { return userEnabled; }
            public void setTemporaryShadowsDisabled(boolean disabled) { tempDisabled = disabled; }
            public boolean isTemporaryShadowsDisabled() { return tempDisabled; }
        }
        ShadowRuntime shadowRuntime = new ShadowRuntime();
        EntityShadowAdaptiveAction shadowAction = new EntityShadowAdaptiveAction(shadowRuntime);
        assertTrue(shadowAction.apply());
        assertTrue(shadowRuntime.tempDisabled);
        // External reset occurs; rollback must not re-toggle or disturb external state.
        shadowRuntime.tempDisabled = false;
        shadowAction.rollback();
        assertFalse(shadowRuntime.tempDisabled);

        class BeRuntime implements BlockEntityDistanceAdaptiveAction.Runtime {
            double scale = 1.0;
            public boolean authorized() { return true; }
            public boolean compatible() { return true; }
            public boolean blockEntityPressure() { return true; }
            public double currentScale() { return scale; }
            public double minimumScale() { return 0.50; }
            public void applyDistanceScale(double s) { scale = s; }
            public void clearDistanceScale() { scale = 1.0; }
        }
        BeRuntime beRuntime = new BeRuntime();
        BlockEntityDistanceAdaptiveAction beAction = new BlockEntityDistanceAdaptiveAction(
                beRuntime, BlockEntityDistanceAdaptiveAction.Level.MODERATE);
        assertTrue(beAction.apply());
        assertEquals(0.70, beRuntime.scale, 1e-4);
        // User/external edit overrides scale during trial.
        beRuntime.scale = 0.60;
        assertFalse(beAction.permitted());
        beAction.rollback();
        assertEquals(0.60, beRuntime.scale, 1e-4);
    }

    @Test
    void settlingWindowAndWorkloadShiftGuardPreventMisattribution() {
        AdaptiveController.Action action = new AdaptiveController.Action() {
            boolean active;
            public String id() { return "particles"; }
            public double qualityCost() { return 0.15; }
            public boolean permitted() { return true; }
            public boolean apply() { active = true; return true; }
            public void rollback() { active = false; }
        };
        AdaptiveController controller = new AdaptiveController(List.of(action), 16.0, PerformanceProfile.BALANCED);
        controller.setSettlingNanos(2 * SECOND);

        double[] baseFeatures = {0.5, 0.2, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1};
        for (int i = 1; i <= 3; i++) {
            controller.tick(w("ctx", 25.0, i * SECOND), baseFeatures, i * SECOND);
        }
        assertEquals(AdaptiveController.State.APPLIED, controller.state());

        // Settling windows (start < 3s + 2s = 5s) are skipped without failing or learning.
        controller.tick(w("ctx", 24.0, 4 * SECOND), baseFeatures, 4 * SECOND);
        controller.tick(w("ctx", 24.0, 5 * SECOND), baseFeatures, 5 * SECOND);
        assertEquals(2L, controller.settlingWindowsSkipped());
        assertEquals(AdaptiveController.State.APPLIED, controller.state());

        // Sudden workload feature shift (particle load spike at index 4) during trial rolls back without penalizing the action.
        double[] shiftedFeatures = {0.5, 0.2, 0.1, 0.1, 0.9, 0.1, 0.1, 0.1, 0.1, 0.1};
        controller.tick(w("ctx", 35.0, 6 * SECOND), shiftedFeatures, 6 * SECOND);
        assertEquals("workload shifted during trial", controller.lastRollbackReason());
        assertTrue(controller.snapshot().isEmpty());

        // After cooldown, a clean trial succeeds and records separated ActionEvidence.
        for (int i = 40; i < 43; i++) {
            controller.tick(w("ctx", 25.0, i * SECOND), baseFeatures, i * SECOND);
        }
        assertEquals(AdaptiveController.State.APPLIED, controller.state());
        for (int i = 45; i < 48; i++) {
            controller.tick(w("ctx", 19.0, i * SECOND), baseFeatures, i * SECOND);
        }
        assertEquals(AdaptiveController.State.RETAINED, controller.state());
        AdaptiveController.ActionEvidence ev = controller.evidenceSnapshot().get("ctx:particles");
        assertNotNull(ev);
        assertEquals(1, ev.observedCount());
        assertEquals(6.0, ev.observedMeanMs(), 1e-6);
        assertTrue(ev.confidence() > 0.0);
    }

    @Test
    void qualityPreservingModeNeverActivatesQualityReducingActions() {
        AdaptiveController.Action qualityReducing = new AdaptiveController.Action() {
            boolean applied;
            public String id() { return "quality_reducer"; }
            public double qualityCost() { return 0.10; }
            public boolean permitted() { return true; }
            public boolean apply() { applied = true; return true; }
            public void rollback() { applied = false; }
        };
        AdaptiveController.Action diagnosticOnly = new AdaptiveController.Action() {
            boolean applied;
            public String id() { return "diagnostic_prediction_throttle"; }
            public double qualityCost() { return 0.0; }
            public boolean permitted() { return true; }
            public boolean apply() { applied = true; return true; }
            public void rollback() { applied = false; }
        };

        AdaptiveController controller = new AdaptiveController(
                List.of(qualityReducing, diagnosticOnly), 16.0, PerformanceProfile.CONSERVATIVE);
        feed(controller, "ctx", 30.0, 1, 4);
        assertEquals("diagnostic_prediction_throttle", controller.activeActionId());
        assertFalse(controller.activeActionIds().contains("quality_reducer"));
    }

    @Test
    void corruptedAndStaleLearningDataAreHandledSafely(@TempDir Path dir) throws Exception {
        Path corruptedFile = dir.resolve("corrupted.dat");
        Files.write(corruptedFile, new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09});

        try (LearningPersistence persistence = new LearningPersistence(
                corruptedFile, "fp1", ex -> fail("corruption should fall back cleanly without throwing"))) {
            Map<String, AdaptiveController.Estimate> loaded = persistence.loaded().get(5, TimeUnit.SECONDS);
            assertTrue(loaded.isEmpty());
            assertEquals(LearningStore.LoadStatus.CORRUPTED, persistence.lastLoadStatus());
            assertTrue(persistence.quarantinedCorruptedFile());
            assertFalse(Files.exists(corruptedFile));
        }

        // Stale entry pruning check
        Path staleFile = dir.resolve("stale.dat");
        LearningStore.save(staleFile, "fp1",
                Map.of("ctx:act", new AdaptiveController.Estimate(2, 2.0, 0.1)));
        long futureNow = System.currentTimeMillis() + LearningStore.DEFAULT_MAX_AGE_MILLIS + 60_000L;
        LearningStore.LoadResult pruned = LearningStore.loadDetailed(
                staleFile, "fp1", LearningStore.DEFAULT_MODEL_VERSION,
                LearningStore.DEFAULT_MAX_AGE_MILLIS, futureNow);
        assertEquals(LearningStore.LoadStatus.STALE_PRUNED, pruned.status());
        assertEquals(1, pruned.prunedStaleEntries());
        assertTrue(pruned.data().isEmpty());
    }

    @Test
    void configMigrationMigratesV0AndV1ToV2PreservingUserSettings() {
        Map<String, Object> v0 = Map.of(
                "diagnostics.enabled", true,
                "diagnostics.overlay", true,
                "general.enableAdaptive", true,
                "adaptive.particleBudget", true,
                "general.profile", "PERFORMANCE",
                "rendering.entityScale", 0.75
        );
        ConfigMigration.MigrationResult result = ConfigMigration.migrate(v0);
        assertEquals(0, result.fromVersion());
        assertEquals(ConfigMigration.CURRENT_VERSION, result.toVersion());
        assertTrue(result.changed());
        assertEquals(ConfigMigration.CURRENT_VERSION, result.migratedConfig().get(ConfigMigration.VERSION_KEY));
        assertEquals(true, result.migratedConfig().get("general.developmentDiagnostics"));
        assertEquals(true, result.migratedConfig().get("general.overlay"));
        assertEquals(true, result.migratedConfig().get("adaptive.enabled"));
        assertEquals(true, result.migratedConfig().get("adaptive.allowAmbientParticles"));
        assertEquals("PERFORMANCE", result.migratedConfig().get("general.profile"));
        assertEquals(0.75, result.migratedConfig().get("rendering.entityScale"));
        assertEquals(false, result.migratedConfig().get("protected.entityDistance"));
        assertFalse(result.migratedKeys().isEmpty());
        assertFalse(result.initializedDefaults().isEmpty());
    }
}
