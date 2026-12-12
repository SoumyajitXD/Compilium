package com.soumyajit.compilium.diagnostics;
import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class MinimalOverlayRegressionTest {
    @Test void recordedFramesBecomeVisibleWithoutDetailedSummary() {
        var values = new LinkedHashMap<String, Object>(CompiliumConfigSchema.defaultsMap());
        values.put("extras.hudMode", "MINIMAL");
        var config = CompiliumConfigSnapshot.validated(2, 1L, values, Map.of());
        var recorder = new FrameTimeRecorder(1024);
        long time = 1_000_000_000L;
        recorder.recordNanos(time);
        for (int i = 0; i < 60; i++) { time += 10_000_000L; recorder.recordNanos(time); }
        double fps = recorder.windowedFps(time, 1_000_000_000L);
        assertEquals(100.0, fps, 0.01);
        var hud = PerformanceHudFormatter.format(config, null, fps, "", "");
        assertEquals("100 FPS", hud.lines()[0]);
        assertEquals(1, hud.lineCount());
    }
    @Test void unavailableAndResetRecoverWithRealRecorder() {
        var values = new LinkedHashMap<String, Object>(CompiliumConfigSchema.defaultsMap());
        values.put("extras.hudMode", "MINIMAL");
        var config = CompiliumConfigSnapshot.validated  (2, 1L, values, Map.of());
        var recorder = new FrameTimeRecorder(1024);
        long time = 1_000_000_000L;
        assertTrue(PerformanceHudFormatter.format(config, null, recorder.windowedFps(time, 1_000_000_000L), "", "").lines()[0].contains("--"));
        recorder.recordNanos(time);
        recorder.recordNanos(time);
        for (int i = 0; i < 60; i++) { time += 10_000_000L; recorder.recordNanos(time); }
        assertEquals("100 FPS", PerformanceHudFormatter.format(config, null, recorder.windowedFps(time, 1_000_000_000L), "", "").lines()[0]);
        recorder.markDiscontinuity();
        assertTrue(Double.isNaN(recorder.windowedFps(time, 1_000_000_000L)));
        for (int i = 0; i < 61; i++) { time += 20_000_000L; recorder.recordNanos(time); }
        assertEquals("50 FPS", PerformanceHudFormatter.format(config, null, recorder.windowedFps(time, 1_000_000_000L), "", "").lines()[0]);
        assertTrue(PerformanceHudFormatter.format(config, null, -1, "", "").lines()[0].contains("--"));
    }
}
