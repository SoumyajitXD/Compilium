package com.soumyajit.compilium.ml;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ServerCamlPredictorPortalSpikeTest {
    @Test
    void singlePortalSpikeDoesNotCollapseConfidenceOrLabelServerTickBound() {
        ServerCamlPredictor predictor = new ServerCamlPredictor();
        CamlPrediction out = new CamlPrediction();

        // Warm up with healthy 15-19ms baseline ticks (matches Overworld baseline before portal)
        for (int i = 0; i < 40; i++) {
            double tickMs = 15.0 + (i % 5);
            assertTrue(predictor.observeAndPredictTick(tickMs, 17.0, 3.0, 0.15, 0.10, 0.22, out));
        }

        // Simulate dimension switch soft reset right before portal chunk-load spike
        predictor.onLifecycleEvent(CamlLifecycleEvent.DIMENSION_CHANGE);
        for (int i = 0; i < 4; i++) {
            double tickMs = 16.0 + (i % 3);
            assertTrue(predictor.observeAndPredictTick(tickMs, 17.0, 3.0, 0.15, 0.20, 0.22, out));
        }

        // Exact rc.1 latest.log scenario: single massive portal spike pushes ewma to 81.1ms
        // while p95 remains ~18.4ms and overloadTicks == 1.
        assertTrue(predictor.observeAndPredictTick(650.0, 81.1, 3.4, 0.15, 0.40, 0.22, out));

        assertTrue(out.isValid());
        assertFalse(out.isSustainedOverload(), "Single portal spike must not be sustained overload");
        assertTrue(out.isTransientSpike(), "Single portal spike must be flagged as transient spike");
        assertNotEquals(WorkloadCategory.SERVER_TICK_BOUND, out.getCategory(),
                "1-tick portal spike (ewma=81.1ms, overloadTicks=1) must not be falsely labeled SERVER_TICK_BOUND");
        assertTrue(out.getConfidence() >= 0.35,
                "Expected calibrated non-zero confidence >= 0.35, got " + out.getConfidence());
        assertTrue(out.getConfidence() <= 0.65,
                "Expected transient spike confidence capped <= 0.65, got " + out.getConfidence());
    }

    @Test
    void sustainedOverloadAfterPortalStillClassifiesAsServerTickBound() {
        ServerCamlPredictor predictor = new ServerCamlPredictor();
        CamlPrediction out = new CamlPrediction();

        for (int i = 0; i < 30; i++) {
            predictor.observeAndPredictTick(16.0, 16.0, 2.0, 0.15, 0.10, 0.25, out);
        }
        // Genuine sustained overload (12 consecutive >= 45ms ticks)
        for (int i = 0; i < 12; i++) {
            predictor.observeAndPredictTick(62.0, 58.0, 5.0, 0.60, 0.30, 0.35, out);
        }

        assertTrue(out.isSustainedOverload());
        assertEquals(WorkloadCategory.SERVER_TICK_BOUND, out.getCategory());
        assertTrue(out.getConfidence() >= 0.40, "Expected sustained overload confidence >= 0.40, got " + out.getConfidence());
    }
}
