package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ParticleAdaptiveActionTest {
    static final class Runtime implements ParticleAdaptiveAction.Runtime {
        boolean authorized = true, pressure = true;
        int baseline = 128, minimum = 64, temporary = -1;
        long version;
        public boolean authorized() { return authorized; }
        public boolean pressure() { return pressure; }
        public int baselineBudget() { return baseline; }
        public int minimumBudget() { return minimum; }
        public long settingsVersion() { return version; }
        public void applyTemporaryBudget(int budget) { temporary = budget; }
        public void clearTemporaryBudget() { temporary = -1; }
    }
    @Test void boundedTemporaryChangeAndRestoration() {
        Runtime r = new Runtime(); ParticleAdaptiveAction action = new ParticleAdaptiveAction(r);
        assertTrue(action.apply()); assertEquals(96, r.temporary); assertEquals(128, r.baseline);
        r.pressure = false; assertTrue(action.permitted());
        action.rollback(); assertEquals(-1, r.temporary); assertEquals(128, r.baseline);
    }
    @Test void authorizationPressureAndMinimumAreRequired() {
        Runtime r = new Runtime(); ParticleAdaptiveAction action = new ParticleAdaptiveAction(r);
        r.authorized = false; assertFalse(action.apply()); r.authorized = true;
        r.pressure = false; assertFalse(action.apply()); r.pressure = true;
        r.minimum = 120; assertTrue(action.apply()); assertEquals(120, r.temporary); action.rollback();
        r.minimum = 128; assertFalse(action.apply());
    }
    @Test void userSettingChangeInvalidatesActiveAction() {
        Runtime r = new Runtime(); ParticleAdaptiveAction action = new ParticleAdaptiveAction(r);
        assertTrue(action.apply()); r.version++; assertFalse(action.permitted()); action.rollback();
        assertEquals(-1, r.temporary);
    }
    @Test void controllerEvaluatesAndRestoresParticleIntervention() {
        Runtime r = new Runtime(); ParticleAdaptiveAction action = new ParticleAdaptiveAction(r);
        AdaptiveController controller = new AdaptiveController(action, 16);
        for (int i = 0; i < 3; i++) {
            long start = i * 2_000_000_000L, end = start + 2_000_000_000L;
            controller.tick(new AdaptiveController.Window("ambient_high", 25, 120, start, end, false, false, false, false), end);
        }
        assertEquals(96, r.temporary);
        for (int i = 3; i < 6; i++) {
            long start = i * 2_000_000_000L, end = start + 2_000_000_000L;
            controller.tick(new AdaptiveController.Window("ambient_high", 20, 120, start, end, false, false, false, false), end);
        }
        assertEquals(AdaptiveController.State.RETAINED, controller.state());
        assertEquals(1, controller.snapshot().get("ambient_high:ambient_particle_budget").count());
        controller.disable(13_000_000_000L);
        assertEquals(-1, r.temporary);
    }
    @Test void distinctTrialLevelsRespectMinimumAndRetainExistingLearningKey() {
        Runtime r = new Runtime();
        ParticleAdaptiveAction gentle = new ParticleAdaptiveAction(r, ParticleAdaptiveAction.Level.GENTLE);
        ParticleAdaptiveAction standard = new ParticleAdaptiveAction(r, ParticleAdaptiveAction.Level.STANDARD);
        assertEquals("ambient_particle_budget_gentle", gentle.id());
        assertEquals("ambient_particle_budget", standard.id());
        assertTrue(gentle.apply()); assertEquals(112, r.temporary);
        gentle.rollback(); assertTrue(standard.apply()); assertEquals(96, r.temporary);
        standard.rollback(); r.minimum = 120;
        assertTrue(gentle.apply()); assertEquals(120, r.temporary); gentle.rollback();
        assertTrue(standard.apply()); assertEquals(120, r.temporary); standard.rollback();
        r.authorized = false; assertFalse(gentle.apply()); assertFalse(standard.apply());
    }
    @Test void trialLevelsStayWithinBoundsForAllSupportedBudgets() {
        for (int baseline = 1; baseline <= 4096; baseline++) {
            Runtime r = new Runtime(); r.baseline = baseline; r.minimum = baseline / 3;
            int last = baseline;
            for (ParticleAdaptiveAction.Level level : ParticleAdaptiveAction.Level.values()) {
                ParticleAdaptiveAction action = new ParticleAdaptiveAction(r, level);
                assertTrue(action.apply());
                assertTrue(r.temporary >= r.minimum && r.temporary < baseline);
                assertTrue(r.temporary <= last);
                last = r.temporary; action.rollback(); assertEquals(-1, r.temporary);
            }
        }
    }
}

