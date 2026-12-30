package com.soumyajit.compilium.extras;

import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.extras.BorderlessFullscreenController.MonitorRect;
import com.soumyajit.compilium.extras.DisplayOptions.BorderlessAttachMode;
import com.soumyajit.compilium.extras.DisplayOptions.FullscreenMode;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DisplayAndFogExtrasTest {
    @Test
    void multiMonitorSelectionPicksLargestOverlap() {
        List<MonitorRect> monitors = List.of(
                new MonitorRect(0, 0, 1920, 1080),
                new MonitorRect(1920, 0, 2560, 1440)
        );
        MonitorRect winOnSecond = new MonitorRect(2100, 100, 854, 480);
        assertEquals(monitors.get(1), BorderlessFullscreenController.selectBestMonitor(winOnSecond, monitors));

        MonitorRect winStraddling = new MonitorRect(1800, 100, 800, 480); // 120px on mon0, 680px on mon1
        assertEquals(monitors.get(1), BorderlessFullscreenController.selectBestMonitor(winStraddling, monitors));
    }

    @Test
    void f11ModeTransitions() {
        assertEquals(FullscreenMode.BORDERLESS, BorderlessFullscreenController.nextModeForF11(FullscreenMode.WINDOWED, BorderlessAttachMode.REPLACE));
        assertEquals(FullscreenMode.WINDOWED, BorderlessFullscreenController.nextModeForF11(FullscreenMode.BORDERLESS, BorderlessAttachMode.REPLACE));
        assertEquals(FullscreenMode.BORDERLESS, BorderlessFullscreenController.nextModeForF11(FullscreenMode.WINDOWED, BorderlessAttachMode.ATTACH));
        assertEquals(FullscreenMode.FULLSCREEN, BorderlessFullscreenController.nextModeForF11(FullscreenMode.BORDERLESS, BorderlessAttachMode.ATTACH));
        assertEquals(FullscreenMode.WINDOWED, BorderlessFullscreenController.nextModeForF11(FullscreenMode.FULLSCREEN, BorderlessAttachMode.ATTACH));
    }

    @Test
    void fogControllerRespectsDimensionsAndShaders() {
        Map<String, Object> map = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        map.put("extras.fogEnabled", true);
        map.put("extras.overworldFogEnabled", false);
        map.put("extras.netherFogEnabled", true);
        CompiliumConfigSnapshot snap = CompiliumConfigSnapshot.validated(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, 1L, map, Map.of());

        assertFalse(CompiliumFogController.isTerrainFogEnabled("minecraft:overworld", false, snap));
        assertTrue(CompiliumFogController.isTerrainFogEnabled("minecraft:the_nether", false, snap));
        // Shader gate always yields fog control to shaders
        assertTrue(CompiliumFogController.isTerrainFogEnabled("minecraft:overworld", true, snap));
    }

    @Test
    void endFogAndTrueDarknessAreStrictNoOpsWhenDisabled() {
        Map<String, Object> offMap = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        offMap.put("extras.fogEnabled", true);
        offMap.put("extras.endFogEnabled", true);
        offMap.put("darkness.mode", "OFF");
        offMap.put("darkness.enableOnEnd", false);
        offMap.put("darkness.endFogBrightness", 50);
        CompiliumConfigSnapshot offSnap = CompiliumConfigSnapshot.validated(
                CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, 1L, offMap, Map.of());

        // When End Fog = ON, Compilium leaves vanilla fogStart/fogEnd untouched
        assertTrue(CompiliumFogController.isTerrainFogEnabled("minecraft:the_end", false, offSnap));
        // When Darkness Mode = OFF, End Fog Brightness = 50% must NOT darken End fog color
        assertEquals(1.0f, CompiliumFogController.computeFogColorScale("minecraft:the_end", false, offSnap), 1e-6f);
        assertFalse(TrueDarknessEngine.isDarknessActive(
                TrueDarknessEngine.Mode.OFF, "minecraft:the_end", false, false, offSnap));

        // Even with Darkness Mode = DARK, enableOnEnd = false keeps End fog scale at 1.0
        Map<String, Object> endOffMap = new LinkedHashMap<>(offMap);
        endOffMap.put("darkness.mode", "DARK");
        endOffMap.put("darkness.enableOnEnd", false);
        endOffMap.put("darkness.endFogBrightness", 50);
        CompiliumConfigSnapshot endOffSnap = CompiliumConfigSnapshot.validated(
                CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, 1L, endOffMap, Map.of());
        assertEquals(1.0f, CompiliumFogController.computeFogColorScale("minecraft:the_end", false, endOffSnap), 1e-6f);
        assertFalse(TrueDarknessEngine.isDarknessActive(
                TrueDarknessEngine.Mode.DARK, "minecraft:the_end", false, false, endOffSnap));

        // When End Fog = OFF, terrain fog is disabled (yields when shaders are active)
        Map<String, Object> noEndFogMap = new LinkedHashMap<>(offMap);
        noEndFogMap.put("extras.endFogEnabled", false);
        CompiliumConfigSnapshot noEndFogSnap = CompiliumConfigSnapshot.validated(
                CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, 1L, noEndFogMap, Map.of());
        assertFalse(CompiliumFogController.isTerrainFogEnabled("minecraft:the_end", false, noEndFogSnap));
        assertTrue(CompiliumFogController.isTerrainFogEnabled("minecraft:the_end", true, noEndFogSnap));
    }

    @Test
    void schemaRejectsInvalidDev19EnumValues() {
        Map<String, Object> map = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        map.put("darkness.mode", "INVALID_MODE");
        assertThrows(CompiliumConfigSchema.ValidationException.class, () -> CompiliumConfigSchema.validate(map));

        map.put("darkness.mode", "OFF");
        map.put("extras.fullscreenMode", "INVALID");
        assertThrows(CompiliumConfigSchema.ValidationException.class, () -> CompiliumConfigSchema.validate(map));
    }

    @Test
    void dimensionDiagEmitsOncePerDimensionAndShaderToggle() {
        CompiliumFogController.resetDimensionDiag();
        // Wait briefly while 0 sections are rendered, then emit once on first rendered frame
        assertFalse(CompiliumFogController.shouldEmitDimensionDiag("minecraft:the_end", false, 0));
        assertTrue(CompiliumFogController.shouldEmitDimensionDiag("minecraft:the_end", false, 24));
        // Subsequent frames in the same dimension/shader state must NOT emit
        assertFalse(CompiliumFogController.shouldEmitDimensionDiag("minecraft:the_end", false, 24));
        // Shader toggle in the same dimension emits once again
        assertTrue(CompiliumFogController.shouldEmitDimensionDiag("minecraft:the_end", true, 24));
        assertFalse(CompiliumFogController.shouldEmitDimensionDiag("minecraft:the_end", true, 24));
        // New dimension emits once
        assertTrue(CompiliumFogController.shouldEmitDimensionDiag("minecraft:overworld", true, 12));
        assertFalse(CompiliumFogController.shouldEmitDimensionDiag("minecraft:overworld", true, 12));

        String line = CompiliumFogController.formatDimensionDiag(
                "minecraft:the_end", false, true, 12.8f, 96.0f, "SPHERICAL",
                0.08f, 0.06f, 0.12f, 1.0f, true, "OFF", false, true, 42, 256);
        assertTrue(line.startsWith("[Compilium Diag] dim=minecraft:the_end shaders=false bossFog=true"));
        assertTrue(line.contains("fogStart=12.80 fogEnd=96.00 fogShape=SPHERICAL"));
        assertTrue(line.contains("darkness=OFF/false fogOcclusion=true sections=42/256"));
    }
}
