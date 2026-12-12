package com.soumyajit.compilium.config;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PerformanceProfileTest {
    @Test void presetsRoundTripAndAreInAllowedTargetRange() {
        for (PerformanceProfile preset : PerformanceProfile.values()) {
            if (preset == PerformanceProfile.CUSTOM) continue;
            assertTrue(preset.targetFps() >= 20 && preset.targetFps() <= 240);
            assertEquals(preset, PerformanceProfile.forTarget(preset.targetFps()));
        }
    }
    @Test void nonPresetTargetsAreCustom() {
        assertEquals(PerformanceProfile.CUSTOM, PerformanceProfile.forTarget(75));
        assertEquals(PerformanceProfile.CUSTOM, PerformanceProfile.forTarget(0));
    }
    @Test void cyclingVisitsEveryPresetAndNeverSelectsCustom() {
        PerformanceProfile p = PerformanceProfile.CONSERVATIVE;
        for (int i = 0; i < 4; i++) {
            p = p.nextPreset();
            assertNotEquals(PerformanceProfile.CUSTOM, p);
        }
        assertEquals(PerformanceProfile.CONSERVATIVE, p);
        assertEquals(PerformanceProfile.CONSERVATIVE, PerformanceProfile.CUSTOM.nextPreset());
    }
}
