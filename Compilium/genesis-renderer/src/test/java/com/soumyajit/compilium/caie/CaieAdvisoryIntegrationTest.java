package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static com.soumyajit.compilium.caie.AdaptiveEngine.*;
import static org.junit.jupiter.api.Assertions.*;

class CaieAdvisoryIntegrationTest {
    private static final long SEC = 1_000_000_000L;
    private static final EnumSet<Action> ALLOWED = EnumSet.of(Action.REDUCE_COSMETIC_PARTICLES);

    private static AdaptiveEngine trainedEngine() {
        AdaptiveEngine engine = new AdaptiveEngine();
        for (int i = 0; i < 160; i++) engine.observeFrame(30.0);
        for (int i = 0; i < 8; i++) engine.recordOutcome(Context.CPU, Action.REDUCE_COSMETIC_PARTICLES, 30.0, 27.0);
        return engine;
    }

    @Test
    void rejectsLowConfidenceWarmupAndOutlierAdvisories() {
        AdaptiveEngine engine = trainedEngine();

        var low = engine.acceptAdvisory(new AdaptiveAdvisory(28.0, 1.6, 0.30, "entity_heavy", true, false, true));
        assertTrue(low.isVetoed());
        assertEquals(PolicyPrecedence.ML_RECOMMENDATION, low.winner());
        assertFalse(engine.hasAcceptedAdvisory());
        assertEquals("low confidence", engine.lastVetoReason());

        var warmup = engine.acceptAdvisory(new AdaptiveAdvisory(28.0, 1.6, 0.95, "entity_heavy", false, false, true));
        assertTrue(warmup.isVetoed());
        assertEquals("ML warmup incomplete", engine.lastVetoReason());

        var outlier = engine.acceptAdvisory(new AdaptiveAdvisory(28.0, 1.6, 0.95, "entity_heavy", true, true, true));
        assertTrue(outlier.isVetoed());
        assertEquals("outlier frame", engine.lastVetoReason());

        var accepted = engine.acceptAdvisory(new AdaptiveAdvisory(29.0, 1.7, 0.88, "entity_heavy", true, false, true));
        assertTrue(accepted.allowed());
        assertTrue(engine.hasAcceptedAdvisory());
        assertEquals("", engine.lastVetoReason());

        CaieDiagnosticState diag = engine.diagnosticState();
        assertTrue(diag.advisoryPresent());
        assertEquals("entity_heavy", diag.workloadCategory());
        assertEquals(0.88, diag.predictionConfidence(), 1e-6);
        assertTrue(diag.formatCompactHudLine().contains("entity_heavy"));
        assertTrue(diag.formatCompactHudLine().contains("88%"));
    }

    @Test
    void safetyCompatAndUserConfigVetoMlRecommendation() {
        AdaptiveEngine engine = trainedEngine();
        engine.acceptAdvisory(new AdaptiveAdvisory(30.0, 1.8, 0.95, "particle_storm", true, false, true));

        var safetyVeto = new PolicyPrecedence.PolicyRequest(
                false, "safety tripped",
                true, "",
                true, "",
                true, "",
                true, "",
                true, "",
                true, "ML recommends apply"
        );
        var resSafety = engine.recommendWithPolicy(Context.CPU, ALLOWED, 16.7, 0L, safetyVeto);
        assertEquals(Decision.HOLD, resSafety.recommendation().decision());
        assertEquals(PolicyPrecedence.SAFETY_CORRECTNESS, resSafety.policyDecision().winner());
        assertEquals("safety tripped", engine.diagnosticState().vetoReason());

        // Active action must be rolled back when a higher tier vetoes it
        engine.applied(Action.REDUCE_COSMETIC_PARTICLES, Context.CPU, 0L);
        var userVeto = new PolicyPrecedence.PolicyRequest(
                true, "",
                true, "",
                true, "",
                false, "user disabled",
                true, "",
                true, "",
                true, "ML recommends keep"
        );
        var resUser = engine.recommendWithPolicy(Context.CPU, ALLOWED, 16.7, 5 * SEC, userVeto);
        assertEquals(Decision.ROLLBACK, resUser.recommendation().decision());
        assertEquals(Action.REDUCE_COSMETIC_PARTICLES, resUser.recommendation().action());
        assertEquals(PolicyPrecedence.USER_CONFIG, resUser.policyDecision().winner());
    }

    @Test
    void sustainedPressureVsTransientSpikeAndRecoveryHysteresis() {
        AdaptiveEngine engine = trainedEngine();
        double target = 16.7;

        // 2 transient spikes must NOT confirm sustained pressure
        assertFalse(engine.observePressureWindow(24.0, target));
        assertFalse(engine.observePressureWindow(25.0, target));
        assertEquals(2, engine.consecutivePressureWindows());
        var held = engine.recommendWithPolicy(Context.CPU, ALLOWED, target, 0L,
                PolicyPrecedence.PolicyRequest.allowAll());
        assertEquals(Decision.HOLD, held.recommendation().decision());
        assertEquals("transient spike unconfirmed", held.policyDecision().vetoReason());

        // Recovery dip resets streak
        assertFalse(engine.observePressureWindow(15.0, target));
        assertEquals(0, engine.consecutivePressureWindows());

        // 3 consecutive high windows confirm sustained pressure
        assertFalse(engine.observePressureWindow(24.0, target));
        assertFalse(engine.observePressureWindow(24.0, target));
        assertTrue(engine.observePressureWindow(24.0, target));
        var applied = engine.recommendWithPolicy(Context.CPU, ALLOWED, target, 0L,
                PolicyPrecedence.PolicyRequest.allowAll());
        assertEquals(Decision.APPLY, applied.recommendation().decision());
        assertEquals(Action.REDUCE_COSMETIC_PARTICLES, applied.recommendation().action());

        // Hysteresis deadband [0.95, 1.10] keeps sustained pressure latched
        assertTrue(engine.observePressureWindow(16.7, target));
        assertTrue(engine.observePressureWindow(16.5, target));

        // 4 consecutive calm windows (< 0.95 * target) clear sustained pressure
        assertTrue(engine.observePressureWindow(14.0, target));
        assertTrue(engine.observePressureWindow(14.0, target));
        assertTrue(engine.observePressureWindow(14.0, target));
        assertFalse(engine.observePressureWindow(14.0, target));
        assertFalse(engine.isSustainedPressure());
    }

    @Test
    void suspendedActionFromOutcomeTrackerIsBlockedInPolicyRecommendation() {
        AdaptiveEngine engine = trainedEngine();
        ActionOutcomeTracker tracker = engine.outcomeTracker();
        int slot = Action.REDUCE_COSMETIC_PARTICLES.ordinal();

        long now = 10 * SEC;
        for (int i = 0; i < ActionOutcomeTracker.DEFAULT_MIN_SAMPLES; i++) {
            tracker.recordBaselineSample(30.0, 1.8, 1);
        }
        // 2 ineffective trials trigger suspension
        for (int trial = 0; trial < ActionOutcomeTracker.DEFAULT_SUSPEND_AFTER_FAILURES; trial++) {
            assertTrue(tracker.beginTrial(slot, now));
            for (int i = 0; i < ActionOutcomeTracker.DEFAULT_MIN_SAMPLES; i++) {
                tracker.recordPostSample(30.0, 1.8, 1);
            }
            tracker.evaluateTrial(now + SEC);
            now = tracker.cooldownUntilNanos(slot) + SEC;
        }

        // Put back into active suspension by checking just before cooldown expiry
        long duringSuspend = tracker.cooldownUntilNanos(slot) - SEC;
        assertTrue(tracker.isSuspended(slot, duringSuspend));

        var res = engine.recommendWithPolicy(Context.CPU, ALLOWED, 16.7, duringSuspend,
                PolicyPrecedence.PolicyRequest.allowAll());
        assertEquals(Decision.HOLD, res.recommendation().decision());
        assertEquals(PolicyPrecedence.CAIE_DECISION, res.policyDecision().winner());
        assertEquals("candidate actions suspended", res.policyDecision().vetoReason());
        assertEquals(1, engine.diagnosticState(duringSuspend).suspendedActionCount());
    }

    @Test
    void clearAdvisoryResetsDiagnosticClutter() {
        AdaptiveEngine engine = trainedEngine();
        engine.acceptAdvisory(new AdaptiveAdvisory(28.0, 1.5, 0.90, "chunk_build", true, false, true));
        assertTrue(engine.diagnosticState().hasDiagnosticDetail());

        engine.clearAdvisory();
        CaieDiagnosticState empty = engine.diagnosticState();
        assertFalse(empty.advisoryPresent());
        assertEquals("", empty.vetoReason());
        assertFalse(empty.hasDiagnosticDetail());
    }
}
