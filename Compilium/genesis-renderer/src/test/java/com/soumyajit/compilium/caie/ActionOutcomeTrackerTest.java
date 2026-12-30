package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;

import static com.soumyajit.compilium.caie.ActionOutcomeTracker.OutcomeVerdict;
import static org.junit.jupiter.api.Assertions.*;

class ActionOutcomeTrackerTest {
    private static final long SEC = 1_000_000_000L;

    private static ActionOutcomeTracker tracker() {
        return new ActionOutcomeTracker(
                4,      // maxActions
                32,     // windowCapacity
                6,      // minSamples
                0.5,    // minBenefitMs
                0.5,    // maxRegressionMs
                0.25,   // workloadDriftThreshold
                10 * SEC,
                80 * SEC,
                2       // suspendAfterFailures
        );
    }

    private static void feedBaseline(ActionOutcomeTracker t, double ms, double pressure, int regime, int count) {
        for (int i = 0; i < count; i++) {
            assertTrue(t.recordBaselineSample(ms, pressure, regime));
        }
    }

    private static void feedPost(ActionOutcomeTracker t, double ms, double pressure, int regime, int count) {
        for (int i = 0; i < count; i++) {
            t.recordPostSample(ms, pressure, regime);
        }
    }

    @Test
    void genuineImprovementReturnsRetainAndClearsFailures() {
        ActionOutcomeTracker t = tracker();
        feedBaseline(t, 25.0, 1.5, 1, 8);
        assertTrue(t.beginTrial(0, 100 * SEC));
        assertEquals(OutcomeVerdict.PENDING, t.evaluateTrial(105 * SEC));

        feedPost(t, 21.0, 1.5, 1, 6);
        assertEquals(OutcomeVerdict.RETAIN, t.evaluateTrial(110 * SEC));
        assertEquals(0, t.failureCount(0));
        assertFalse(t.isSuspended(0, 110 * SEC));
        assertEquals(0, t.suspendedActionCount(110 * SEC));

        var eval = t.lastEvaluation();
        assertEquals(0, eval.actionSlot());
        assertEquals(OutcomeVerdict.RETAIN, eval.verdict());
        assertEquals(4.0, eval.benefitMs(), 1e-6);
    }

    @Test
    void regressionRevertsThenSuspendsWithExponentialBackoff() {
        ActionOutcomeTracker t = tracker();
        long now = 100 * SEC;

        // First ineffective/regressing trial -> REVERT, cooldown = 10s
        feedBaseline(t, 24.0, 1.4, 1, 8);
        assertTrue(t.beginTrial(1, now));
        feedPost(t, 26.0, 1.4, 1, 6);
        assertEquals(OutcomeVerdict.REVERT, t.evaluateTrial(now + 5 * SEC));
        assertEquals(1, t.failureCount(1));
        assertFalse(t.isSuspended(1, now + 6 * SEC));
        assertFalse(t.canApply(1, now + 10 * SEC));
        assertEquals(now + 15 * SEC, t.cooldownUntilNanos(1));

        // After first cooldown expires, second regressing trial -> SUSPEND, cooldown = 20s (2x backoff)
        now += 20 * SEC;
        assertTrue(t.canApply(1, now));
        assertTrue(t.beginTrial(1, now));
        feedPost(t, 24.1, 1.4, 1, 6); // negligible benefit (ineffective)
        assertEquals(OutcomeVerdict.SUSPEND, t.evaluateTrial(now + 5 * SEC));
        assertEquals(2, t.failureCount(1));
        assertEquals(1, t.suspensionCount(1));
        assertTrue(t.isSuspended(1, now + 10 * SEC));
        assertEquals(1, t.suspendedActionCount(now + 10 * SEC));
        assertEquals(now + 25 * SEC, t.cooldownUntilNanos(1));

        // Third ineffective trial after expiry -> cooldown = 40s (4x backoff)
        now += 30 * SEC;
        assertFalse(t.isSuspended(1, now));
        assertTrue(t.beginTrial(1, now));
        feedPost(t, 24.0, 1.4, 1, 6);
        assertEquals(OutcomeVerdict.SUSPEND, t.evaluateTrial(now + 5 * SEC));
        assertEquals(now + 45 * SEC, t.cooldownUntilNanos(1));

        // Fourth trial capped at maxCooldownNanos (80s)
        now += 50 * SEC;
        assertTrue(t.beginTrial(1, now));
        feedPost(t, 24.0, 1.4, 1, 6);
        assertEquals(OutcomeVerdict.SUSPEND, t.evaluateTrial(now + 5 * SEC));
        assertEquals(now + 85 * SEC, t.cooldownUntilNanos(1));
    }

    @Test
    void workloadShiftMarksInconclusiveWithoutPenalizingAction() {
        ActionOutcomeTracker t = tracker();
        feedBaseline(t, 25.0, 1.5, 1, 8);
        assertTrue(t.beginTrial(0, 100 * SEC));

        // Apparent huge drop, but pressure dropped by > 25% -> workload shift!
        feedPost(t, 12.0, 0.7, 1, 6);
        assertEquals(OutcomeVerdict.INCONCLUSIVE, t.evaluateTrial(110 * SEC));
        assertEquals(0, t.failureCount(0));
        assertEquals(0, t.suspensionCount(0));
        assertTrue(t.lastReason().contains("pressure"));

        // Regime change also yields INCONCLUSIVE without penalty
        assertTrue(t.beginTrial(0, 120 * SEC));
        feedPost(t, 32.0, 1.5, 2, 6);
        assertEquals(OutcomeVerdict.INCONCLUSIVE, t.evaluateTrial(130 * SEC));
        assertEquals(0, t.failureCount(0));
        assertTrue(t.lastReason().contains("regime"));
    }

    @Test
    void invalidSamplesAndClockReversalAreHandledSafely() {
        ActionOutcomeTracker t = tracker();
        assertFalse(t.recordBaselineSample(Double.NaN, 1.0, 0));
        assertFalse(t.recordBaselineSample(-5.0, 1.0, 0));
        assertFalse(t.recordBaselineSample(16.0, Double.NaN, 0));
        assertEquals(0, t.baselineSampleCount());

        feedBaseline(t, 20.0, 1.2, 0, 6);
        assertTrue(t.beginTrial(0, 100 * SEC));
        feedPost(t, 15.0, 1.2, 0, 6);
        assertEquals(OutcomeVerdict.INCONCLUSIVE, t.evaluateTrial(90 * SEC));
        assertEquals("clock moved backwards", t.lastReason());
        assertEquals(0, t.failureCount(0));
        assertEquals(-1, t.activeTrialSlot());
    }

    @Test
    void noisySingleSpikeDoesNotPreventRetainOfGenuineBenefit() {
        ActionOutcomeTracker t = tracker();
        feedBaseline(t, 28.0, 1.6, 1, 8);
        assertTrue(t.beginTrial(2, 10 * SEC));

        // 5 frames at 20ms and 1 transient GC-like spike at 35ms.
        // Median = 20ms, EWMA still well below 28ms -> genuine improvement survives spike.
        feedPost(t, 20.0, 1.6, 1, 5);
        t.recordPostSample(35.0, 1.6, 1);
        assertEquals(OutcomeVerdict.RETAIN, t.evaluateTrial(20 * SEC));
    }

    @Test
    void noisyZeroBenefitOscillationPreventsThrashing() {
        ActionOutcomeTracker t = tracker();
        long now = 0L;
        feedBaseline(t, 25.0, 1.5, 1, 10);

        // Alternating +0.3ms / -0.3ms jitter -> no genuine benefit; tracker suspends after 2 attempts.
        int applied = 0;
        for (int attempt = 0; attempt < 5; attempt++) {
            now += 5 * SEC;
            if (t.canApply(0, now) && t.beginTrial(0, now)) {
                applied++;
                for (int s = 0; s < 6; s++) {
                    t.recordPostSample((s % 2 == 0) ? 24.7 : 25.3, 1.5, 1);
                }
                t.evaluateTrial(now + 2 * SEC);
            }
        }
        assertEquals(2, applied, "Tracker must suspend after 2 ineffective attempts and block attempts 3-5 inside cooldown window");
    }

    @Test
    void outOfRangeSlotsAndConcurrentTrialsAreRejected() {
        ActionOutcomeTracker t = tracker();
        assertFalse(t.canApply(-1, 0L));
        assertFalse(t.canApply(4, 0L));
        assertFalse(t.isSuspended(99, 0L));

        feedBaseline(t, 25.0, 1.5, 1, 8);
        assertTrue(t.beginTrial(0, 10 * SEC));
        assertFalse(t.canApply(1, 11 * SEC));
        assertFalse(t.beginTrial(1, 11 * SEC));
        t.cancelTrial();
        assertTrue(t.canApply(1, 12 * SEC));
    }
}
