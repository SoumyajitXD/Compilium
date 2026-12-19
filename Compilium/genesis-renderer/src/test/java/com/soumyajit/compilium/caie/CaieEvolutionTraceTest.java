package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deterministic synthetic trace simulations for CAIE stability, quality conservation,
 * compatibility restrictions, lifecycle transitions, and quality recovery.
 * Results are synthetic controller traces, not in-game FPS claims.
 */
class CaieEvolutionTraceTest {
    private static final long TWO_SEC = 2_000_000_000L;

    private static AdaptiveController.Action fakeAction(
            String id, double qualityCost, AtomicBoolean permitted, AtomicBoolean activeFlag) {
        return new AdaptiveController.Action() {
            @Override public String id() { return id; }
            @Override public String conflictGroup() { return id; }
            @Override public double qualityCost() { return qualityCost; }
            @Override public boolean permitted() { return permitted.get(); }
            @Override public boolean apply() { activeFlag.set(true); return true; }
            @Override public void rollback() { activeFlag.set(false); }
        };
    }

    private static AdaptiveController.Window win(long idx, String ctx, double ms, boolean gc, boolean transition) {
        long start = idx * TWO_SEC;
        return AdaptiveController.Window.movementAware(
                ctx, ms, 120, start, start + TWO_SEC, 1.0, gc, transition, false,
                ms * 1.2, ms * 1.4, 0.0, Double.NaN);
    }

    @Test
    void stableHighFpsConservesVisualQuality() {
        AtomicBoolean perm = new AtomicBoolean(true);
        AtomicBoolean active = new AtomicBoolean(false);
        AdaptiveController ctrl = new AdaptiveController(
                List.of(fakeAction("entity_dist_slight", 0.25, perm, active)),
                1000.0 / 150.0, PerformanceProfile.AGGRESSIVE);

        for (long i = 1; i <= 15; i++) {
            ctrl.tick(win(i, "p0_e0_s0", 5.2, false, false), (i + 1) * TWO_SEC);
        }
        assertFalse(active.get());
        assertEquals(AdaptiveController.State.OBSERVING, ctrl.state());
        assertEquals(0.0, ctrl.activeQualityBudgetUsed(), 1e-9);
    }

    @Test
    void sustainedLowFpsAppliesRetainsAndRecoversWhenPressureSubsides() {
        AtomicBoolean perm = new AtomicBoolean(true);
        AtomicBoolean active = new AtomicBoolean(false);
        AdaptiveController ctrl = new AdaptiveController(
                List.of(fakeAction("entity_dist_slight", 0.25, perm, active)),
                1000.0 / 150.0, PerformanceProfile.AGGRESSIVE);
        ctrl.setSettlingNanos(0L);

        long t = 1;
        // 3 baseline windows at 11.0 ms (missed 6.67 ms target) -> triggers trial
        for (int i = 0; i < 4; i++) {
            ctrl.tick(win(t, "p0_e1_s0", active.get() ? 7.5 : 11.0, false, false), (t + 1) * TWO_SEC);
            t++;
        }
        assertTrue(active.get(), "Action should be applied/retained under sustained low FPS");

        // Evaluate trial -> retained
        for (int i = 0; i < 3; i++) {
            ctrl.tick(win(t, "p0_e1_s0", 7.5, false, false), (t + 1) * TWO_SEC);
            t++;
        }
        assertEquals(AdaptiveController.State.RETAINED, ctrl.state());
        assertTrue(active.get());

        // Pressure subsides well below target (5.0 ms < 6.67 * 0.90) -> recovers quality
        for (int i = 0; i < 5; i++) {
            ctrl.tick(win(t, "p0_e1_s0", 5.0, false, false), (t + 1) * TWO_SEC);
            t++;
        }
        assertFalse(active.get(), "Action should roll back to restore visual quality");
    }

    @Test
    void rejectsGcAndTransitionWindowsAndRespectsPermissionsAndReload() {
        AtomicBoolean perm = new AtomicBoolean(false);
        AtomicBoolean active = new AtomicBoolean(false);
        AdaptiveController ctrl = new AdaptiveController(
                List.of(fakeAction("cloud_dist_reduced", 0.15, perm, active)),
                1000.0 / 150.0, PerformanceProfile.AGGRESSIVE);
        ctrl.setSettlingNanos(0L);

        // No permitted actions -> stays observing
        for (long i = 1; i <= 5; i++) {
            ctrl.tick(win(i, "p0_e0_s0", 12.0, false, false), (i + 1) * TWO_SEC);
        }
        assertFalse(active.get());

        // Permit action, but feed GC and transition-contaminated windows -> rejected
        perm.set(true);
        for (long i = 6; i <= 10; i++) {
            ctrl.tick(win(i, "p0_e0_s0", 25.0, (i % 2 == 0), (i % 2 != 0)), (i + 1) * TWO_SEC);
        }
        assertFalse(active.get());
        assertTrue(ctrl.rejectedObservations() >= 5);

        // Clean slow windows -> activates, then world reload rolls back cleanly
        for (long i = 11; i <= 20; i++) {
            ctrl.tick(win(i, "p0_e0_s0", active.get() ? 7.0 : 12.0, false, false), (i + 1) * TWO_SEC);
        }
        assertTrue(active.get(), "Expected action active, state=" + ctrl.state() + ", expl=" + ctrl.explanation());
        ctrl.resetForLifecycleTransition(22 * TWO_SEC, "world reload");
        assertFalse(active.get());
        assertEquals(AdaptiveController.State.COOLDOWN, ctrl.state());
    }
}
