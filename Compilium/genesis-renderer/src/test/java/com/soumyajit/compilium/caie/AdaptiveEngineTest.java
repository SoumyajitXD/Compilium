package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;
import java.util.EnumSet;
import static com.soumyajit.compilium.caie.AdaptiveEngine.*;
import static org.junit.jupiter.api.Assertions.*;

class AdaptiveEngineTest {
    private static final EnumSet<Action> ALLOWED = EnumSet.of(Action.REDUCE_COSMETIC_PARTICLES);
    private static AdaptiveEngine trained() {
        AdaptiveEngine engine = new AdaptiveEngine();
        for (int i = 0; i < 160; i++) engine.observeFrame(30);
        for (int i = 0; i < 8; i++) engine.recordOutcome(Context.CPU, Action.REDUCE_COSMETIC_PARTICLES, 30, 27);
        return engine;
    }
    @Test void invalidObservationsDoNotPoisonForecast() {
        AdaptiveEngine engine = new AdaptiveEngine();
        assertTrue(Double.isNaN(engine.predictedFrameMs()));
        assertFalse(engine.observeFrame(Double.NaN)); assertFalse(engine.observeFrame(-1));
        assertEquals(0, engine.observationCount());
        for (int i = 0; i < 200; i++) engine.observeFrame(20);
        assertEquals(20, engine.predictedFrameMs(), 0.0001);
        engine.resetObservations(); assertTrue(Double.isNaN(engine.predictedFrameMs()));
    }
    @Test void requiresMeasurementsContextPermissionAndPressure() {
        AdaptiveEngine engine = trained();
        assertEquals(Decision.APPLY, engine.recommend(Context.CPU, ALLOWED, 16.7, 0).decision());
        assertEquals(Decision.HOLD, engine.recommend(Context.GPU, ALLOWED, 16.7, 0).decision());
        assertEquals(Decision.HOLD, engine.recommend(Context.UNKNOWN, ALLOWED, 16.7, 0).decision());
        assertEquals(Decision.HOLD, engine.recommend(Context.CPU, EnumSet.noneOf(Action.class), 16.7, 0).decision());
        assertEquals(Decision.HOLD, engine.recommend(Context.CPU, ALLOWED, 30, 0).decision());
        engine.resetLearning();
        assertEquals(Decision.HOLD, engine.recommend(Context.CPU, ALLOWED, 16.7, 0).decision());
    }
    @Test void uncertainOrHarmfulOutcomesDoNotRecommendAction() {
        AdaptiveEngine engine = new AdaptiveEngine();
        for (int i = 0; i < 160; i++) engine.observeFrame(30);
        for (int i = 0; i < 8; i++) engine.recordOutcome(Context.CPU, Action.REDUCE_COSMETIC_PARTICLES, 30, i % 2 == 0 ? 10 : 40);
        assertEquals(Decision.HOLD, engine.recommend(Context.CPU, ALLOWED, 16, 0).decision());
        assertThrows(IllegalArgumentException.class, () -> engine.recordOutcome(Context.UNKNOWN, Action.REDUCE_COSMETIC_PARTICLES, 30, 20));
    }
    @Test void rollbackAndCooldownAreExplicitAndSafe() {
        AdaptiveEngine engine = trained();
        engine.applied(Action.REDUCE_COSMETIC_PARTICLES, Context.CPU, 0);
        assertEquals(Decision.HOLD, engine.recommend(Context.CPU, ALLOWED, 16, 1).decision());
        assertEquals(Decision.ROLLBACK, engine.checkRegression(20, 23).decision());
        assertEquals(Decision.ROLLBACK, engine.recommend(Context.GPU, ALLOWED, 16, 1).decision());
        assertEquals(Decision.ROLLBACK, engine.recommend(Context.CPU, EnumSet.noneOf(Action.class), 16, 1).decision());
        engine.rolledBack(1);
        assertEquals(Decision.HOLD, engine.recommend(Context.CPU, ALLOWED, 16, 2).decision());
        assertEquals(Decision.APPLY, engine.recommend(Context.CPU, ALLOWED, 16, 30_000_000_001L).decision());
    }
}
