package io.compilium.benchmarkrecorder;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class MotionEvidenceTest {
    @Test void tracks_largest_movement_even_if_player_returns() {
        MotionEvidence evidence = new MotionEvidence();
        evidence.sample(0, 64, 0, 359, 0);
        evidence.sample(3, 68, 0, 1, 10);
        evidence.sample(0, 64, 0, 359, 0);
        assertEquals(3, evidence.samples());
        assertEquals(5.0, evidence.maxDistance());
        assertEquals(2.0F, evidence.maxYawDelta());
        assertTrue(evidence.json().contains("\"maxPitchDeltaDegrees\":10.0"));
    }

    @Test void ignores_non_finite_coordinates() {
        MotionEvidence evidence = new MotionEvidence();
        evidence.sample(Double.NaN, 64, 0, 0, 0);
        evidence.sample(1, 64, 0, Float.POSITIVE_INFINITY, 0);
        assertEquals(0, evidence.samples());
    }

    @Test void recognizes_supported_modes_and_rejects_unknown() {
        assertEquals("stationary", NeutralRecorderSession.modeFromProperty("stationary"));
        assertEquals("rotation", NeutralRecorderSession.modeFromProperty("rotation"));
        assertEquals("traversal", NeutralRecorderSession.modeFromProperty("traversal"));
        assertEquals("gui", NeutralRecorderSession.modeFromProperty("gui"));
        assertThrows(IllegalArgumentException.class, () -> NeutralRecorderSession.modeFromProperty("other"));
    }
}
