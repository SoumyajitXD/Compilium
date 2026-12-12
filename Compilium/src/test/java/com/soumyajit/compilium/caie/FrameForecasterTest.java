package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class FrameForecasterTest {
    @Test void evaluatesBeforeUpdatingAndRejectsInvalidData() {
        FrameForecaster f = new FrameForecaster();
        assertTrue(Double.isNaN(f.forecast().millis()));
        assertTrue(f.observe(10));
        assertTrue(f.observe(20));
        assertEquals(10, f.forecast().meanAbsoluteError(), 1e-9);
        var before = f.forecast();
        assertFalse(f.observe(Double.NaN));
        assertFalse(f.observe(Double.POSITIVE_INFINITY));
        assertFalse(f.observe(0));
        assertFalse(f.observe(10001));
        assertEquals(before, f.forecast());
        assertEquals(2, f.observations());
    }
    @Test void stableSeriesConvergesAndResetForgetsHistory() {
        FrameForecaster f = new FrameForecaster();
        for (int i = 0; i < 200; i++) f.observe(16.7);
        assertEquals(16.7, f.forecast().millis(), 1e-9);
        assertEquals(0, f.forecast().meanAbsoluteError(), 1e-9);
        f.reset();
        assertEquals(0, f.observations());
        assertTrue(Double.isNaN(f.forecast().millis()));
    }
    @Test void isolatedPauseDoesNotProduceAnUnboundedTrend() {
        FrameForecaster f = new FrameForecaster();
        for (int i = 0; i < 200; i++) f.observe(16);
        f.observe(10000);
        assertTrue(f.forecast().millis() < 25);
        for (int i = 0; i < 200; i++) f.observe(16);
        assertEquals(16, f.forecast().millis(), .01);
    }
    @Test void chronologicalNoisyReplayRemainsBounded() {
        FrameForecaster f = new FrameForecaster();
        Random random = new Random(9147);
        double sum = 0;
        for (int i = 0; i < 4000; i++) {
            double value = (i < 2000 ? 18 : 30) + random.nextGaussian();
            if (i > 0) {
                double prediction = f.forecast().millis();
                assertTrue(Double.isFinite(prediction) && prediction > 0 && prediction <= 10000);
                if (i > 2100) sum += Math.abs(value - prediction);
            }
            f.observe(value);
        }
        assertTrue(sum / 1899 < 2.0);
        assertEquals(3999, f.forecast().evaluated());
    }
    @Test void persistentTrendCanBeSelectedOnlyAfterEvaluationWarmup() {
        FrameForecaster f = new FrameForecaster();
        for (int i = 0; i < 30; i++) f.observe(10 + i * .05);
        assertEquals(FrameForecaster.Model.EXPONENTIAL, f.forecast().model());
        for (int i = 30; i < 1000; i++) f.observe(10 + i * .05);
        assertNotEquals(FrameForecaster.Model.EXPONENTIAL, f.forecast().model());
    }
}
