package com.soumyajit.compilium.diagnostics;

import com.soumyajit.compilium.client.DiagnosticOverlay;
import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Invokes the production cache update, without starting Minecraft or drawing a GUI. */
class OverlayProductionReadoutTest {
    @Test void productionReadoutSwitchesModesAndRecoversAfterReset() throws Exception {
        Method update = DiagnosticOverlay.class.getDeclaredMethod("updateCachedReadout",
                CompiliumConfigSnapshot.class, FrameTimeRecorder.class, long.class, long.class);
        update.setAccessible(true);
        Field cache = DiagnosticOverlay.class.getDeclaredField("cachedHud");
        cache.setAccessible(true);
        Field graph = DiagnosticOverlay.class.getDeclaredField("graphCount");
        graph.setAccessible(true);
        var recorder = new FrameTimeRecorder(8192);
        long now = 1_000_000_000L;
        recorder.recordNanos(now);
        for (int i = 0; i < 60; i++) recorder.recordNanos(now += 10_000_000L);
        for (String mode : new String[]{"MINIMAL", "DETAILED", "ADVANCED", "MINIMAL"}) {
            var values = new LinkedHashMap<String, Object>(CompiliumConfigSchema.defaultsMap());
            values.put("extras.fpsOverlayEnabled", true);
            values.put("extras.hudMode", mode);
            values.put("extras.hudShowAdaptiveStatus", false);
            values.put("extras.hudShowOptimizations", false);
            var snap = CompiliumConfigSnapshot.validated(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, 1, values, Map.of());
            DiagnosticOverlay.refresh(snap);
            update.invoke(null, snap, recorder, now, 500_000_000L);
            var hud = (PerformanceHudFormatter.FormattedHud) cache.get(null);
            assertTrue(hud.lines()[0].startsWith("100 FPS"));
            if (mode.equals("MINIMAL")) { assertEquals(1, hud.lineCount()); assertEquals(0, graph.getInt(null)); }
        }
        recorder.markDiscontinuity();
        var snap = CompiliumConfigSnapshot.defaults();
        update.invoke(null, snap, recorder, now, 500_000_000L);
        assertTrue(((PerformanceHudFormatter.FormattedHud) cache.get(null)).lines()[0].contains("--"));
    }
}
