package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CaieStatusResolverTest {
    private static CaieStatusResolver.Context base() {
        return new CaieStatusResolver.Context(
                true, true, true, true, true, true, false, 0L,
                false, "", false, "",
                AdaptiveController.State.OBSERVING, List.of(),
                8.0, 6.667, 0.0, 1.25
        );
    }

    @Test
    void reproducesManualTestConfigSequenceAsNoPermittedActions() {
        // Reproduces Forge1.20.1 and Still Watching Next compilium-settings.dat:
        // adaptive.enabled=true, general.developmentDiagnostics=true, all adaptive.allow*=false
        var ctx = new CaieStatusResolver.Context(
                true, true, true, false, false, true, false, 0L,
                false, "", false, "",
                AdaptiveController.State.OBSERVING, List.of(),
                Double.NaN, 6.667, 0.0, 0.60
        );
        var res = CaieStatusResolver.resolve(ctx);
        assertEquals(CaieStatusResolver.EffectiveState.NO_ELIGIBLE_ACTIONS, res.state());
        assertEquals("CAIE: INACTIVE (no permitted actions)", res.hudLine());
    }

    @Test
    void distinguishesAllInactiveAndActiveStates() {
        var disabled = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, false, true, true, true, true, false, 0L,
                false, "", false, "", AdaptiveController.State.OBSERVING, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.DISABLED_BY_USER, disabled.state());
        assertTrue(disabled.hudLine().contains("disabled by user"));

        var noDiag = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, false, true, true, true, false, 0L,
                false, "", false, "", AdaptiveController.State.OBSERVING, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.OBSERVING, noDiag.state());

        var compat = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, false, true, false, 0L,
                false, "", false, "", AdaptiveController.State.OBSERVING, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.COMPATIBILITY_RESTRICTED, compat.state());

        var waiting = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, false, false, 0L,
                false, "", false, "", AdaptiveController.State.OBSERVING, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.WAITING_FOR_WORLD, waiting.state());
        assertEquals("CAIE: WAITING (world unavailable or paused)", waiting.hudLine());

        var capped = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, true, true, 0L,
                false, "", false, "", AdaptiveController.State.OBSERVING, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.FRAME_CAP_LIMITED, capped.state());

        var warmup = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, true, false, 9L,
                false, "", false, "", AdaptiveController.State.OBSERVING, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.WARMING_UP, warmup.state());
        assertEquals("CAIE: WARMING UP (9s)", warmup.hudLine());

        var targetMet = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, true, false, 0L,
                false, "", false, "", AdaptiveController.State.OBSERVING, List.of(), 5.5, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.TARGET_SATISFIED, targetMet.state());

        var active = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, true, false, 0L,
                false, "", false, "", AdaptiveController.State.RETAINED, List.of("entity_dist_slight"), 9.0, 6.667, 0.25, 1.25));
        assertEquals(CaieStatusResolver.EffectiveState.ACTIVE, active.state());
        assertEquals("CAIE: ACTIVE | entity_dist_slight", active.hudLine());

        var budgetFull = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, true, false, 0L,
                false, "", false, "", AdaptiveController.State.RETAINED, List.of("section_dist_compact"), 9.0, 6.667, 1.25, 1.25));
        assertEquals(CaieStatusResolver.EffectiveState.QUALITY_BUDGET_EXHAUSTED, budgetFull.state());

        var cooldown = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, true, false, 0L,
                false, "", false, "", AdaptiveController.State.COOLDOWN, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.RECOVERY_COOLDOWN, cooldown.state());

        var safety = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                true, true, true, true, true, true, false, 0L,
                true, "oscillation", false, "", AdaptiveController.State.DEGRADED, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.SAFE_FALLBACK, safety.state());

        var initErr = CaieStatusResolver.resolve(new CaieStatusResolver.Context(
                false, true, true, true, true, true, false, 0L,
                false, "", true, "disk full", AdaptiveController.State.OBSERVING, List.of(), 8.0, 6.667, 0.0, 1.0));
        assertEquals(CaieStatusResolver.EffectiveState.INITIALIZATION_ERROR, initErr.state());
    }
}
