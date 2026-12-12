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
    void schemaRejectsInvalidDev19EnumValues() {
        Map<String, Object> map = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        map.put("darkness.mode", "INVALID_MODE");
        assertThrows(CompiliumConfigSchema.ValidationException.class, () -> CompiliumConfigSchema.validate(map));

        map.put("darkness.mode", "OFF");
        map.put("extras.fullscreenMode", "INVALID");
        assertThrows(CompiliumConfigSchema.ValidationException.class, () -> CompiliumConfigSchema.validate(map));
    }
}
