package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PolicyPrecedenceTest {

    @Test
    void exactSevenTierOrderingAndOverrides() {
        PolicyPrecedence[] ordered = PolicyPrecedence.values();
        assertEquals(7, ordered.length);
        assertEquals(PolicyPrecedence.SAFETY_CORRECTNESS, ordered[0]);
        assertEquals(PolicyPrecedence.COMPATIBILITY, ordered[1]);
        assertEquals(PolicyPrecedence.SIDE_RESTRICTION, ordered[2]);
        assertEquals(PolicyPrecedence.USER_CONFIG, ordered[3]);
        assertEquals(PolicyPrecedence.RESTART_REQUIRED, ordered[4]);
        assertEquals(PolicyPrecedence.CAIE_DECISION, ordered[5]);
        assertEquals(PolicyPrecedence.ML_RECOMMENDATION, ordered[6]);

        for (int i = 0; i < ordered.length; i++) {
            assertEquals(i + 1, ordered[i].rank());
            assertFalse(ordered[i].overrides(ordered[i]));
            for (int j = i + 1; j < ordered.length; j++) {
                assertTrue(ordered[i].overrides(ordered[j]),
                        ordered[i] + " must override " + ordered[j]);
                assertFalse(ordered[j].overrides(ordered[i]),
                        ordered[j] + " must not override " + ordered[i]);
            }
        }
    }

    @Test
    void highestDisallowingTierAlwaysWins() {
        // Tier 1 beats everything else
        var d1 = PolicyPrecedence.evaluate(
                false, "unsafe mutation",
                false, "shader conflict",
                false, "server side only",
                false, "disabled by user",
                false, "needs restart",
                false, "cooldown active",
                true, "ML says apply"
        );
        assertTrue(d1.isVetoed());
        assertEquals(PolicyPrecedence.SAFETY_CORRECTNESS, d1.winner());
        assertEquals("unsafe mutation", d1.vetoReason());

        // Tier 2 beats 3..7
        var d2 = PolicyPrecedence.evaluate(
                true, "",
                false, "shader conflict",
                false, "server side only",
                false, "disabled by user",
                false, "needs restart",
                false, "cooldown active",
                true, "ML says apply"
        );
        assertEquals(PolicyPrecedence.COMPATIBILITY, d2.winner());
        assertEquals("shader conflict", d2.vetoReason());

        // Tier 3 beats 4..7
        var d3 = PolicyPrecedence.evaluate(
                true, "",
                true, "",
                false, "dedicated server",
                false, "disabled by user",
                false, "needs restart",
                false, "cooldown active",
                true, "ML says apply"
        );
        assertEquals(PolicyPrecedence.SIDE_RESTRICTION, d3.winner());
        assertEquals("dedicated server", d3.vetoReason());

        // Tier 4 beats 5..7
        var d4 = PolicyPrecedence.evaluate(
                true, "",
                true, "",
                true, "",
                false, "user locked off",
                false, "needs restart",
                false, "cooldown active",
                true, "ML says apply"
        );
        assertEquals(PolicyPrecedence.USER_CONFIG, d4.winner());
        assertEquals("user locked off", d4.vetoReason());

        // Tier 5 beats 6..7
        var d5 = PolicyPrecedence.evaluate(
                true, "",
                true, "",
                true, "",
                true, "",
                false, "restart required",
                false, "cooldown active",
                true, "ML says apply"
        );
        assertEquals(PolicyPrecedence.RESTART_REQUIRED, d5.winner());
        assertEquals("restart required", d5.vetoReason());

        // Tier 6 beats 7
        var d6 = PolicyPrecedence.evaluate(
                true, "",
                true, "",
                true, "",
                true, "",
                true, "",
                false, "action suspended",
                true, "ML says apply"
        );
        assertEquals(PolicyPrecedence.CAIE_DECISION, d6.winner());
        assertEquals("action suspended", d6.vetoReason());

        // Tier 7 vetoes when it declines to recommend
        var d7 = PolicyPrecedence.evaluate(
                true, "",
                true, "",
                true, "",
                true, "",
                true, "",
                true, "",
                false, "low confidence"
        );
        assertTrue(d7.isVetoed());
        assertEquals(PolicyPrecedence.ML_RECOMMENDATION, d7.winner());
        assertEquals("low confidence", d7.vetoReason());

        // All tiers allow
        var allow = PolicyPrecedence.evaluate(PolicyPrecedence.PolicyRequest.allowAll());
        assertTrue(allow.allowed());
        assertFalse(allow.isVetoed());
        assertEquals(PolicyPrecedence.CAIE_DECISION, allow.winner());
    }

    @Test
    void advisoryEvaluationRejectsNullInvalidWarmupOutlierAndLowConfidence() {
        assertEquals(PolicyPrecedence.ML_RECOMMENDATION,
                PolicyPrecedence.evaluateAdvisory(null, 0.6).winner());
        assertTrue(PolicyPrecedence.evaluateAdvisory(null, 0.6).isVetoed());

        AdaptiveAdvisory invalid = new AdaptiveAdvisory(25.0, 1.5, 0.9, "entity_heavy", true, false, false);
        assertEquals("invalid advisory", PolicyPrecedence.evaluateAdvisory(invalid, 0.6).vetoReason());

        AdaptiveAdvisory warmup = new AdaptiveAdvisory(25.0, 1.5, 0.9, "entity_heavy", false, false, true);
        assertEquals("ML warmup incomplete", PolicyPrecedence.evaluateAdvisory(warmup, 0.6).vetoReason());

        AdaptiveAdvisory outlier = new AdaptiveAdvisory(25.0, 1.5, 0.9, "entity_heavy", true, true, true);
        assertEquals("outlier frame", PolicyPrecedence.evaluateAdvisory(outlier, 0.6).vetoReason());

        AdaptiveAdvisory lowConf = new AdaptiveAdvisory(25.0, 1.5, 0.45, "entity_heavy", true, false, true);
        assertEquals("low confidence", PolicyPrecedence.evaluateAdvisory(lowConf, 0.6).vetoReason());

        AdaptiveAdvisory nanPred = new AdaptiveAdvisory(Double.NaN, 1.5, 0.9, "entity_heavy", true, false, true);
        assertTrue(PolicyPrecedence.evaluateAdvisory(nanPred, 0.6).isVetoed());

        AdaptiveAdvisory valid = new AdaptiveAdvisory(25.0, 1.5, 0.85, "entity_heavy", true, false, true);
        assertTrue(PolicyPrecedence.evaluateAdvisory(valid, 0.6).allowed());
    }

    @Test
    void blankVetoReasonFallsBackToTierLabel() {
        var decision = PolicyPrecedence.PolicyDecision.veto(PolicyPrecedence.USER_CONFIG, "   ");
        assertTrue(decision.isVetoed());
        assertTrue(decision.vetoReason().contains("user config"));
    }
}
