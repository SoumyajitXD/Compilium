package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.Map;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AdaptiveControllerTest {
    static final long SECOND = 1_000_000_000L;
    static class Action implements AdaptiveController.Action {
        boolean allowed = true, active; int applies, rollbacks;
        public String id() { return "maintenance"; }
        public boolean permitted() { return allowed; }
        public boolean apply() { active = true; applies++; return true; }
        public void rollback() { active = false; rollbacks++; }
    }
    static AdaptiveController.Window w(double ms, long end) { return new AdaptiveController.Window("stable", ms, 120, end - SECOND, end, false, false, false, false); }
    static void three(AdaptiveController c, double ms, long start) { for (int i = 0; i < 3; i++) { long end = start + i * SECOND; c.tick(w(ms, end), end); } }
    @Test void appliesMeasuresRetainsAndRollsBackOnPermissionChange() {
        Action a = new Action(); AdaptiveController c = new AdaptiveController(a, 16);
        three(c, 25, 1 * SECOND); assertTrue(a.active);
        three(c, 20, 8 * SECOND); assertEquals(AdaptiveController.State.RETAINED, c.state());
        assertEquals(5, c.snapshot().get("stable:maintenance").mean(), 1e-9);
        a.allowed = false; c.tick(w(20, 12 * SECOND), 12 * SECOND); assertFalse(a.active); assertEquals(1, a.rollbacks);
    }
    @Test void permissionRevocationDuringStackedTrialRollsBackAllActions() {
        Action first = new Action() { @Override public double qualityCost() { return 0.1; } };
        Action second = new Action() {
            @Override public String id() { return "particles"; }
            @Override public double qualityCost() { return 0.1; }
        };
        AdaptiveController c = new AdaptiveController(List.of(first, second), 16);
        three(c, 30, SECOND);
        three(c, 25, 8 * SECOND);
        assertEquals(AdaptiveController.State.RETAINED, c.state());
        // The retained action must first pass its three-second minimum duration.
        three(c, 25, 13 * SECOND);
        assertTrue(first.active);
        assertTrue(second.active);
        first.allowed = false;
        c.tick(w(23, 17 * SECOND), 17 * SECOND);
        assertFalse(first.active);
        assertFalse(second.active);
        assertEquals(AdaptiveController.State.COOLDOWN, c.state());
        assertFalse(c.snapshot().containsKey("stable:particles"));
    }
    @Test void protectingEntityDistanceDuringTrialRevokesWithoutWaitingForAnotherWindow() {
        class EntityRuntime implements EntityDistanceAdaptiveAction.Runtime {
            boolean locked; double temporary = 1.0; double user = 1.0;
            public boolean authorized() { return !locked; }
            public boolean compatible() { return true; }
            public boolean entityPressure() { return true; }
            public double userBaseScale() { return user; }
            public double temporaryScale() { return temporary; }
            public double minimumScale() { return 0.25; }
            public void setTemporaryScale(double value) { temporary = value; }
        }
        EntityRuntime runtime = new EntityRuntime();
        var action = new EntityDistanceAdaptiveAction(runtime, EntityDistanceAdaptiveAction.Level.MODERATE);
        var controller = new AdaptiveController(action, 16);
        three(controller, 30, SECOND);
        assertTrue(runtime.temporary < 1.0);
        runtime.locked = true;
        assertFalse(controller.revalidatePermissions(4 * SECOND));
        assertEquals(1.0, runtime.temporary);
        assertTrue(controller.snapshot().isEmpty());
        assertFalse(action.permitted());
    }
    @Test void revocationDoesNotOverwriteSubsequentEntityDistanceChange() {
        class EntityRuntime implements EntityDistanceAdaptiveAction.Runtime {
            boolean locked; double temporary = 1.0;
            public boolean authorized() { return !locked; }
            public boolean compatible() { return true; }
            public boolean entityPressure() { return true; }
            public double userBaseScale() { return 1.0; }
            public double temporaryScale() { return temporary; }
            public double minimumScale() { return 0.25; }
            public void setTemporaryScale(double value) { temporary = value; }
        }
        EntityRuntime runtime = new EntityRuntime();
        var action = new EntityDistanceAdaptiveAction(runtime, EntityDistanceAdaptiveAction.Level.MODERATE);
        var controller = new AdaptiveController(action, 16);
        three(controller, 30, SECOND);
        runtime.temporary = 0.9; runtime.locked = true;
        controller.revalidatePermissions(4 * SECOND);
        assertEquals(0.9, runtime.temporary);
    }    @Test void changedWorkloadRollsBackRetainedActionWithoutMisattributingRegression() {
        Action a = new Action(); AdaptiveController c = new AdaptiveController(a, 16);
        three(c, 30, SECOND);
        three(c, 25, 8 * SECOND);
        assertEquals(AdaptiveController.State.RETAINED, c.state());
        Map<String, AdaptiveController.Estimate> before = c.snapshot();
        long end = 12 * SECOND;
        c.tick(new AdaptiveController.Window("different", 50, 120, end - SECOND, end,
                false, false, false, false), end);
        assertFalse(a.active);
        assertEquals("workload context changed", c.lastRollbackReason());
        assertEquals(before, c.snapshot());
    }
    @Test void staleDifferentContextDoesNotRevokeRetainedAction() {
        Action a = new Action(); AdaptiveController c = new AdaptiveController(a, 16);
        three(c, 30, SECOND);
        three(c, 25, 8 * SECOND);
        assertEquals(AdaptiveController.State.RETAINED, c.state());
        c.tick(new AdaptiveController.Window("different", 50, 120, 8 * SECOND, 9 * SECOND,
                false, false, false, false), 11 * SECOND);
        assertTrue(a.active);
        assertEquals(AdaptiveController.State.RETAINED, c.state());
    }
    @Test void failedRollbackRetainsOwnershipForRecovery() {
        Action broken = new Action() { @Override public void rollback() { throw new IllegalStateException(); } };
        MultiActionArbiter arbiter = new MultiActionArbiter();
        arbiter.register(new MultiActionArbiter.Descriptor(broken.id(), "group", 1, 0.1, broken));
        assertTrue(arbiter.beginTrial(broken.id(), 1));
        assertThrows(IllegalStateException.class, arbiter::rollbackTrial);
        assertTrue(arbiter.isTrialInProgress());
        assertTrue(arbiter.hasActiveActions());
        assertNotNull(arbiter.tokenFor(broken.id()));
        assertFalse(arbiter.canTrial(broken.id(), 1));
    }
    @Test void contaminationRollsBackWithoutLearningAndCooldownBlocks() {
        Action a = new Action(); AdaptiveController c = new AdaptiveController(a, 16);
        three(c, 30, SECOND);
        c.tick(new AdaptiveController.Window("stable", 20, 120, 4 * SECOND, 5 * SECOND, true, false, false, false), 5 * SECOND);
        assertFalse(a.active); assertTrue(c.snapshot().isEmpty());
        three(c, 30, 10 * SECOND); assertEquals(1, a.applies);
        three(c, 30, 40 * SECOND); assertEquals(2, a.applies);
    }
    @Test void rejectsNoisyUnhelpfulActionAndLearnsAgainstRepeatingIt() {
        Action a = new Action(); AdaptiveController c = new AdaptiveController(a, 16);
        c.restore(Map.of("stable:maintenance", new AdaptiveController.Estimate(3, -1, 1)));
        three(c, 25, SECOND); assertEquals(0, a.applies);
        c.resetLearning(); three(c, 25, 5 * SECOND); assertTrue(a.active);
        three(c, 25, 12 * SECOND); assertFalse(a.active); assertEquals(1, c.snapshot().size());
    }
    @Test void invalidDataAndClockReversalFailClosed() {
        Action a = new Action(); AdaptiveController c = new AdaptiveController(a, 16);
        c.tick(w(Double.NaN, SECOND), SECOND); three(c, 25, 2 * SECOND); assertTrue(a.active);
        c.tick(w(20, SECOND), SECOND); assertFalse(a.active); assertTrue(c.snapshot().isEmpty());
    }
    @Test void rejectsOverlappingAndNoisyWindowsWithoutLearning() {
        Action a = new Action(); AdaptiveController c = new AdaptiveController(a, 16);
        c.tick(w(25, SECOND), SECOND); c.tick(w(40, 2 * SECOND), 2 * SECOND); c.tick(w(25, 3 * SECOND), 3 * SECOND);
        assertEquals(0, a.applies);
        three(c, 25, 5 * SECOND); assertTrue(a.active);
        c.tick(new AdaptiveController.Window("stable", 20, 120, 6 * SECOND, 8 * SECOND, false, false, false, false), 8 * SECOND);
        assertFalse(a.active); assertTrue(c.snapshot().isEmpty());
    }
    @Test void partiallyAppliedActionIsRolledBackWhenApplyThrows() {
        Action a = new Action() { @Override public boolean apply() { active = true; throw new IllegalStateException("failed"); } };
        AdaptiveController c = new AdaptiveController(a, 16);
        three(c, 25, SECOND);
        assertFalse(a.active); assertEquals(1, a.rollbacks); assertEquals(AdaptiveController.State.COOLDOWN, c.state());
    }
    @Test void partiallyAppliedActionIsRestoredWhenApplyReturnsFalse() {
        Action a = new Action() { @Override public boolean apply() { active = true; return false; } };
        AdaptiveController c = new AdaptiveController(a, 16);
        three(c, 25, SECOND);
        assertFalse(a.active); assertEquals(1, a.rollbacks);
        assertEquals(AdaptiveController.State.COOLDOWN, c.state());
        assertTrue(c.snapshot().isEmpty());
    }
    @Test void registrySerializesExperimentsAndAttributesOutcomesSeparately() {
        Action first = new Action();
        Action second = new Action() { @Override public String id() { return "particles"; } };
        AdaptiveController c = new AdaptiveController(List.of(first, second), 16);
        three(c, 25, SECOND); assertTrue(first.active); assertFalse(second.active);
        three(c, 25, 8 * SECOND); assertFalse(first.active);
        assertEquals(0, c.snapshot().get("stable:maintenance").mean());
        three(c, 25, 40 * SECOND); assertTrue(second.active); assertFalse(first.active);
        three(c, 20, 47 * SECOND); assertEquals(5, c.snapshot().get("stable:particles").mean());
        c.disable(51 * SECOND); assertFalse(second.active);
    }
    @Test void registryRejectsDuplicateIdsAndSkipsUnauthorizedActions() {
        Action first = new Action(), second = new Action();
        assertThrows(IllegalArgumentException.class, () -> new AdaptiveController(List.of(first, second), 16));
        first.allowed = false;
        Action permitted = new Action() { @Override public String id() { return "other"; } };
        AdaptiveController c = new AdaptiveController(List.of(first, permitted), 16);
        three(c, 25, SECOND); assertFalse(first.active); assertTrue(permitted.active);
    }
    @Test void learningPersistsBoundedlyAndRejectsCorruptionAndFingerprintChanges(@TempDir Path dir) throws Exception {
        Path path = dir.resolve("learning.dat");
        Map<String, AdaptiveController.Estimate> model = Map.of("cpu:maintenance", new AdaptiveController.Estimate(2, 1.5, 0.5));
        LearningStore.save(path, "forge47.config1", model);
        assertEquals(model, LearningStore.load(path, "forge47.config1"));
        assertTrue(LearningStore.load(path, "different").isEmpty());
        byte[] modified = Files.readAllBytes(path); modified[modified.length - 9] ^= 1; Files.write(path, modified);
        assertTrue(LearningStore.load(path, "forge47.config1").isEmpty());
        Files.write(path, new byte[]{1, 2, 3}); assertTrue(LearningStore.load(path, "forge47.config1").isEmpty());
        Files.write(path, new byte[20000]); assertTrue(LearningStore.load(path, "forge47.config1").isEmpty());
    }
}
