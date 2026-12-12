package com.soumyajit.compilium.extras;

import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TrueDarknessEngineTest {
    private static CompiliumConfigSnapshot snapWith(Map<String, Object> overrides) {
        Map<String, Object> map = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        map.putAll(overrides);
        return CompiliumConfigSnapshot.validated(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, 1L, map, Map.of());
    }

    @Test
    void shaderGateDisablesTrueDarkness() {
        CompiliumConfigSnapshot snap = snapWith(Map.of("darkness.mode", "PITCH_BLACK"));
        assertTrue(TrueDarknessEngine.isDarknessActive(TrueDarknessEngine.Mode.PITCH_BLACK, "minecraft:overworld", true, false, snap));
        assertFalse(TrueDarknessEngine.isDarknessActive(TrueDarknessEngine.Mode.PITCH_BLACK, "minecraft:overworld", true, true, snap));
        assertFalse(TrueDarknessEngine.isDarknessActive(TrueDarknessEngine.Mode.OFF, "minecraft:overworld", true, false, snap));
    }

    @Test
    void dimensionSelectionAndWhitelist() {
        CompiliumConfigSnapshot snap = snapWith(Map.of(
                "darkness.mode", "DARK",
                "darkness.enableOnOverworld", true,
                "darkness.enableOnNether", false,
                "darkness.enableOnEnd", true,
                "darkness.enableOnSkyless", true,
                "darkness.enableInOtherDimensions", false,
                "darkness.dimensionWhitelist", List.of("twilightforest:twilight_forest", "aether:*")
        ));
        assertTrue(TrueDarknessEngine.isDimensionEnabled("minecraft:overworld", true, snap));
        assertFalse(TrueDarknessEngine.isDimensionEnabled("minecraft:the_nether", false, snap));
        assertTrue(TrueDarknessEngine.isDimensionEnabled("minecraft:the_end", false, snap));
        assertTrue(TrueDarknessEngine.isDimensionEnabled("mod:cave_dim", false, snap));
        assertTrue(TrueDarknessEngine.isDimensionEnabled("twilightforest:twilight_forest", true, snap));
        assertTrue(TrueDarknessEngine.isDimensionEnabled("aether:the_aether", true, snap));
        assertFalse(TrueDarknessEngine.isDimensionEnabled("undergarden:undergarden", true, snap));
    }

    @Test
    void moonPhaseInterpolationAndFloor() {
        assertEquals(0.0f, TrueDarknessEngine.computeMoonFactor(0.0f, true, 0, 25), 1e-5f);
        assertEquals(0.25f, TrueDarknessEngine.computeMoonFactor(1.0f, true, 0, 25), 1e-5f);
        assertEquals(0.125f, TrueDarknessEngine.computeMoonFactor(0.5f, true, 0, 25), 1e-5f);
        assertEquals(0.0f, TrueDarknessEngine.computeMoonFactor(1.0f, false, 0, 25), 1e-5f);

        assertEquals(0.25f, TrueDarknessEngine.computeEffectiveFloor(TrueDarknessEngine.Mode.PITCH_BLACK, 0.25f, true, true), 1e-5f);
        assertEquals(0.0f, TrueDarknessEngine.computeEffectiveFloor(TrueDarknessEngine.Mode.PITCH_BLACK, 0.25f, false, false), 1e-5f);
    }

    @Test
    void lightmapTransformPreservesBlockLightAndNightVision() {
        int original = 0xFF808080; // R=128, G=128, B=128
        int darkened = TrueDarknessEngine.transformLightmapPixel(original, 0, 0, 0.0f, 0.0f, false, 0.0f, 0.0f);
        assertEquals(0xFF000000, darkened);

        int preservedBlock = TrueDarknessEngine.transformLightmapPixel(original, 10, 0, 0.0f, 0.0f, true, 0.0f, 0.0f);
        assertEquals(original, preservedBlock);

        int preservedNv = TrueDarknessEngine.transformLightmapPixel(original, 0, 0, 0.0f, 0.0f, false, 1.0f, 0.0f);
        assertEquals(original, preservedNv);
    }

    @Test
    void netherAndEndFogBrightnessScaling() {
        CompiliumConfigSnapshot snap = snapWith(Map.of(
                "darkness.mode", "DARK",
                "darkness.enableOnNether", true,
                "darkness.netherFogBrightness", 50,
                "darkness.enableOnEnd", false,
                "darkness.endFogBrightness", 20
        ));
        assertEquals(0.5f, TrueDarknessEngine.computeNetherFogScale(snap), 1e-5f);
        assertEquals(1.0f, TrueDarknessEngine.computeEndFogScale(snap), 1e-5f);
    }
}
