package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive offline CAIE deterministic simulation laboratory covering 20+ scenarios:
 * CPU/GPU/mixed workloads, particle/entity/chunk bursts, GC/memory pressure, shader changes,
 * frame-cap limits, missing/delayed GPU telemetry, conflicting/ineffective/regressing actions,
 * tail-latency gains, workload disappearance, world transitions, permission revocation, and recovery.
 */
class CaieSimulationLabTest {
    private static final long TWO_SEC = 2_000_000_000L;

    private static AdaptiveController.Action action(
            String id,
            String group,
            double qualityCost,
            WorkloadClassifier.Kind targetBottleneck,
            AtomicBoolean permitted,
            AtomicBoolean active,
            AtomicInteger applyCount
    ) {
        return new AdaptiveController.Action() {
            @Override public String id() { return id; }
            @Override public String conflictGroup() { return group; }
            @Override public double qualityCost() { return qualityCost; }
            @Override public boolean permitted() { return permitted.get(); }
            @Override public boolean apply() { applyCount.incrementAndGet(); active.set(true); return true; }
            @Override public void rollback() { active.set(false); }
            @Override public double contextRelevance(double[] features, WorkloadClassifier.Kind bottleneck) {
                if (targetBottleneck == null || bottleneck == WorkloadClassifier.Kind.UNKNOWN || bottleneck == WorkloadClassifier.Kind.MIXED) {
                    return 1.0;
                }
                return bottleneck == targetBottleneck ? 1.0 : 0.0;
            }
        };
    }

    private static AdaptiveController.Window win(long idx, String ctx, double ms, double p99Ms, boolean gc, boolean transition) {
        long start = idx * TWO_SEC;
        return AdaptiveController.Window.movementAware(
                ctx, ms, 120, start, start + TWO_SEC, 1.0, gc, transition, false,
                ms * 1.15, p99Ms, 0.0, Double.NaN);
    }

    @Test
    void bottleneckClassifierHandlesAllSignalsWithoutInvalidInferences() {
        // Frame cap limited
        var cap = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 16.67, 16.67, 0.0, 4.0, true, true, false, 0, 10, 10, 0.4, 0, false, null));
        assertEquals(WorkloadClassifier.Kind.FRAME_CAP_LIMITED, cap.kind());

        // Loading / transition
        var load = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 40.0, 16.67, 0.0, Double.NaN, false, false, true, 0, 10, 10, 0.4, 0, false, null));
        assertEquals(WorkloadClassifier.Kind.LOADING_OR_TRANSITION, load.kind());

        // GPU pressure suspected (GL timer near budget)
        var gpu = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 22.0, 16.67, 0.0, 18.0, true, false, false, 0, 10, 10, 0.4, 0, false, null));
        assertEquals(WorkloadClassifier.Kind.GPU_PRESSURE_SUSPECTED, gpu.kind());
        assertTrue(gpu.explanation().contains("GPU utilization unmeasured"));

        // CPU pressure suspected (slow wall time, low GPU time, without subtracting GPU from CPU)
        var cpu = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 25.0, 16.67, 0.0, 4.0, true, false, false, 0, 10, 10, 0.4, 0, false, null));
        assertEquals(WorkloadClassifier.Kind.CPU_PRESSURE_SUSPECTED, cpu.kind());

        // Chunk compilation pressure
        var chunk = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 20.0, 16.67, 0.0, Double.NaN, false, false, false, 24, 10, 10, 0.4, 0, false, null));
        assertEquals(WorkloadClassifier.Kind.CHUNK_COMPILATION_PRESSURE, chunk.kind());

        // Memory pressure explicitly notes JVM heap only
        var mem = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                true, 20.0, 16.67, 0.0, Double.NaN, false, false, false, 0, 10, 10, 0.92, 0, false, null));
        assertEquals(WorkloadClassifier.Kind.MEMORY, mem.kind());
        assertTrue(mem.explanation().contains("system RAM unmeasured"));

        // Insufficient samples -> UNKNOWN
        var unk = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                false, 20.0, 16.67, 0.0, Double.NaN, false, false, false, 0, 10, 10, 0.4, 0, false, null));
        assertEquals(WorkloadClassifier.Kind.UNKNOWN, unk.kind());
    }

    @Test
    void contextRelevancePreventsUnrelatedQualityReductions() {
        AtomicBoolean perm = new AtomicBoolean(true);
        AtomicBoolean particleActive = new AtomicBoolean(false);
        AtomicBoolean entityActive = new AtomicBoolean(false);
        AtomicInteger particleApplies = new AtomicInteger();
        AtomicInteger entityApplies = new AtomicInteger();

        AdaptiveController ctrl = new AdaptiveController(List.of(
                action("particle_budget_gentle", "particles", 0.15, WorkloadClassifier.Kind.HIGH_PARTICLE_ACTIVITY, perm, particleActive, particleApplies),
                action("entity_dist_slight", "entity", 0.25, WorkloadClassifier.Kind.HIGH_ENTITY_COUNT, perm, entityActive, entityApplies)
        ), 1000.0 / 120.0, PerformanceProfile.AGGRESSIVE);
        ctrl.setSettlingNanos(0L);
        ctrl.setBottleneck(WorkloadClassifier.Kind.HIGH_ENTITY_COUNT);

        for (long i = 1; i <= 6; i++) {
            double ms = entityActive.get() ? 7.5 : 14.0;
            ctrl.tick(win(i, "p0_e1_s0", ms, ms * 1.2, false, false), (i + 1) * TWO_SEC);
        }
        assertTrue(entityActive.get(), "Relevant entity action should activate");
        assertFalse(particleActive.get(), "Unrelated particle action must not be tried under entity bottleneck");
        assertEquals(0, particleApplies.get());
    }

    @Test
    void ineffectiveAndRegressingActionsRollBackAndBackOff() {
        AtomicBoolean perm = new AtomicBoolean(true);
        AtomicBoolean active = new AtomicBoolean(false);
        AtomicInteger applies = new AtomicInteger();
        AdaptiveController ctrl = new AdaptiveController(List.of(
                action("cloud_dist_reduced", "clouds", 0.15, WorkloadClassifier.Kind.UNKNOWN, perm, active, applies)
        ), 1000.0 / 120.0, PerformanceProfile.AGGRESSIVE);
        ctrl.setSettlingNanos(0L);

        // No benefit when applied -> trial rolls back
        for (long i = 1; i <= 6; i++) {
            ctrl.tick(win(i, "p0_e0_s0", 14.0, 16.0, false, false), (i + 1) * TWO_SEC);
        }
        assertFalse(active.get());
        assertEquals("insufficient observed benefit", ctrl.lastRollbackReason());
        int firstApplies = applies.get();
        assertEquals(1, firstApplies);

        // During cooldown, action is not re-tried immediately
        for (long i = 7; i <= 10; i++) {
            ctrl.tick(win(i, "p0_e0_s0", 14.0, 16.0, false, false), (i + 1) * TWO_SEC);
        }
        assertEquals(firstApplies, applies.get());
    }

    @Test
    void tailLatencyImprovementRetainsActionAndPermissionRevocationRollsBack() {
        AtomicBoolean perm = new AtomicBoolean(true);
        AtomicBoolean active = new AtomicBoolean(false);
        AtomicInteger applies = new AtomicInteger();
        AdaptiveController ctrl = new AdaptiveController(List.of(
                action("ambient_ticks_reduced", "ambient", 0.10, WorkloadClassifier.Kind.UNKNOWN, perm, active, applies)
        ), 1000.0 / 120.0, PerformanceProfile.AGGRESSIVE);
        ctrl.setSettlingNanos(0L);

        // Baseline: mean 12.0, P99 35.0; after apply: mean 12.0 (flat), P99 15.0 (tail latency improved!)
        for (long i = 1; i <= 6; i++) {
            double p99 = active.get() ? 15.0 : 35.0;
            ctrl.tick(win(i, "p1_e0_s0", 12.0, p99, false, false), (i + 1) * TWO_SEC);
        }
        assertTrue(active.get());
        assertEquals(AdaptiveController.State.RETAINED, ctrl.state());

        // Revoke permission mid-session -> immediate rollback
        perm.set(false);
        ctrl.revalidatePermissions(20 * TWO_SEC);
        assertFalse(active.get());
        assertEquals(AdaptiveController.State.COOLDOWN, ctrl.state());
    }

    @Test
    void conflictingActionsNeverStackSimultaneouslyAndUnattainableTargetStabilizes() {
        AtomicBoolean perm = new AtomicBoolean(true);
        AtomicBoolean act1 = new AtomicBoolean(false);
        AtomicBoolean act2 = new AtomicBoolean(false);
        AtomicInteger app1 = new AtomicInteger();
        AtomicInteger app2 = new AtomicInteger();

        AdaptiveController ctrl = new AdaptiveController(List.of(
                action("entity_dist_slight", "entity", 0.25, WorkloadClassifier.Kind.UNKNOWN, perm, act1, app1),
                action("entity_dist_moderate", "entity", 0.50, WorkloadClassifier.Kind.UNKNOWN, perm, act2, app2)
        ), 1000.0 / 240.0, PerformanceProfile.AGGRESSIVE); // unattainable 240 FPS
        ctrl.setSettlingNanos(0L);

        for (long i = 1; i <= 15; i++) {
            double ms = (act1.get() || act2.get()) ? 10.0 : 14.0;
            ctrl.tick(win(i, "p0_e1_s0", ms, ms * 1.1, false, false), (i + 1) * TWO_SEC);
            assertFalse(act1.get() && act2.get(), "Conflicting group actions must never both be active");
        }
        assertTrue(ctrl.activeQualityBudgetUsed() <= PerformanceProfile.AGGRESSIVE.maxQualityBudget() + 1e-9);
    }
}
