package com.soumyajit.compilium.diagnostics;

import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;

class OverlayModeMatrixTest {
    private static Stream<String> modes() { return Stream.of("MINIMAL", "DETAILED", "ADVANCED"); }
    private static Stream<org.junit.jupiter.params.provider.Arguments> transitions() {
        return Stream.of("MINIMAL", "DETAILED", "ADVANCED").flatMap(from ->
                Stream.of("MINIMAL", "DETAILED", "ADVANCED").filter(to -> !to.equals(from))
                        .map(to -> org.junit.jupiter.params.provider.Arguments.of(from, to)));
    }
    private static CompiliumConfigSnapshot config(String mode, long revision) {
        var values = new LinkedHashMap<String, Object>(CompiliumConfigSchema.defaultsMap());
        values.put("extras.fpsOverlayEnabled", true);
        values.put("extras.hudMode", mode);
        values.put("extras.hudBrandingVisible", true);
        return CompiliumConfigSnapshot.validated(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, revision, values, Map.of());
    }
    private static PerformanceHudFormatter.FormattedHud present(FrameTimeRecorder recorder, long now, String mode) {
        FrameTimeStatistics.Summary summary = null;
        if (!mode.equals("MINIMAL")) {
            double[] samples = new double[8192];
            int count = recorder.copyRecent(samples.length, samples);
            if (count >= 2) summary = FrameTimeStatistics.summarize(samples, count);
        }
        return PerformanceHudFormatter.format(config(mode, 1), summary,
                recorder.windowedFps(now, 1_000_000_000L), "CAIE: MONITORING", "Core options: 4/8 configured");
    }
    @ParameterizedTest @MethodSource("modes")
    void startupWarmupAndReset(String mode) {
        FrameTimeRecorder recorder = new FrameTimeRecorder(8192);
        long now = 1_000_000_000L;
        assertTrue(present(recorder, now, mode).lines()[0].contains("--"));
        recorder.recordNanos(now);
        assertTrue(Double.isNaN(recorder.recordNanos(now)));
        for (int i = 0; i < 60; i++) recorder.recordNanos(now += 10_000_000L);
        var hud = present(recorder, now, mode);
        assertTrue(hud.lines()[0].startsWith("100 FPS"));
        assertFalse(Arrays.stream(hud.lines()).filter(java.util.Objects::nonNull).anyMatch(s -> s.contains("Compilium")));
        if (mode.equals("MINIMAL")) {
            assertEquals(1, hud.lineCount());
            assertEquals("100 FPS", hud.lines()[0]);
            assertFalse(hud.showGraph());
        }
        recorder.markDiscontinuity();
        assertTrue(present(recorder, now, mode).lines()[0].contains("--"));
        recorder.recordNanos(now += 10_000_000_000L);
        for (int i = 0; i < 30; i++) recorder.recordNanos(now += 20_000_000L);
        assertTrue(present(recorder, now, mode).lines()[0].startsWith("50 FPS"));
    }
    @ParameterizedTest @MethodSource("transitions")
    void modeChangesUseCurrentRecorderWithoutAddingSamples(String from, String to) {
        FrameTimeRecorder recorder = new FrameTimeRecorder(8192);
        long now = 1_000_000_000L;
        recorder.recordNanos(now);
        for (int i = 0; i < 60; i++) recorder.recordNanos(now += 10_000_000L);
        int count = recorder.sampleCount();
        assertTrue(present(recorder, now, from).lines()[0].startsWith("100 FPS"));
        assertTrue(present(recorder, now, to).lines()[0].startsWith("100 FPS"));
        assertEquals(count, recorder.sampleCount());
        for (int i = 0; i < 60; i++) recorder.recordNanos(now += 20_000_000L);
        assertTrue(present(recorder, now, to).lines()[0].startsWith("50 FPS"));
    }
}
