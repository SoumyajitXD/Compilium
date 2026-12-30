package com.soumyajit.compilium.diagnostics;

import com.soumyajit.compilium.caie.CaieDiagnosticState;
import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PerformanceHudTest {

    @Test
    void ringBufferWraparoundAndCopyRecentPreserveChronologicalOrder() {
        FrameTimeRecorder rec = new FrameTimeRecorder(5);
        long t = 1_000_000_000L;
        assertTrue(Double.isNaN(rec.recordNanos(t))); // anchor
        for (int i = 1; i <= 7; i++) {
            t += i * 1_000_000L; // 1ms, 2ms, 3ms, 4ms, 5ms, 6ms, 7ms
            assertEquals(i, rec.recordNanos(t), 1e-6);
        }
        assertEquals(5, rec.sampleCount());
        double[] dest = new double[5];
        int copied = rec.copyRecent(5, dest);
        assertEquals(5, copied);
        assertArrayEquals(new double[]{3.0, 4.0, 5.0, 6.0, 7.0}, dest, 1e-6);

        double[] subset = new double[3];
        assertEquals(3, rec.copyRecent(3, subset));
        assertArrayEquals(new double[]{5.0, 6.0, 7.0}, subset, 1e-6);
    }

    @Test
    void invalidAndZeroDurationSamplesAreIgnoredWithoutBreakingAnchor() {
        FrameTimeRecorder rec = new FrameTimeRecorder(8);
        assertTrue(Double.isNaN(rec.recordNanos(100_000_000L)));
        assertTrue(Double.isNaN(rec.recordNanos(100_000_000L))); // zero
        assertTrue(Double.isNaN(rec.recordNanos(99_000_000L)));  // backwards
        assertEquals(9.0, rec.recordNanos(109_000_000L), 1e-6);
        assertEquals(1, rec.sampleCount());
    }

    @Test
    void discontinuityAndResetHandlePausesCleanly() {
        FrameTimeRecorder rec = new FrameTimeRecorder(8);
        rec.recordNanos(1_000_000_000L);
        rec.recordNanos(1_016_000_000L); // 16 ms
        assertEquals(1, rec.sampleCount());

        rec.markDiscontinuity();
        // Next frame after a 5-second pause only re-anchors and does not record 5000 ms
        assertTrue(Double.isNaN(rec.recordNanos(6_016_000_000L)));
        assertEquals(0, rec.sampleCount());
        assertEquals(10.0, rec.recordNanos(6_026_000_000L), 1e-6);
        assertEquals(1, rec.sampleCount());

        rec.reset();
        assertEquals(0, rec.sampleCount());
    }

    @Test
    void statisticsComputeExactAverageFpsPercentilesAndLows() {
        // 100 samples: 98 frames at 10ms, 1 frame at 20ms, 1 frame at 50ms.
        // Total elapsed = 980 + 20 + 50 = 1050 ms -> avg FPS = 100000 / 1050 = 95.238
        // Slowest 1% (k=1) = 50ms -> 1% low = 20.0 FPS
        // Slowest 0.1% (k=1) = 50ms -> 0.1% low = 20.0 FPS
        double[] samples = new double[100];
        for (int i = 0; i < 98; i++) samples[i] = 10.0;
        samples[98] = 20.0;
        samples[99] = 50.0;
        double[] scratch = new double[100];

        FrameTimeStatistics.Summary s = FrameTimeStatistics.summarizeInto(samples, 100, scratch, 20, 100);
        assertEquals(100, s.sampleCount());
        assertEquals(1000.0 * 100.0 / 1050.0, s.averageFps(), 1e-6);
        assertEquals(20.0, s.onePercentLowFps(), 1e-6);
        assertTrue(Double.isNaN(s.pointOnePercentLowFps()));
        assertEquals(10.0, s.p95Ms(), 1e-6);
        assertEquals(20.0, s.p99Ms(), 1e-6);
        assertEquals(50.0, s.worstMs(), 1e-6);
    }

    @Test
    void insufficientSamplesMarkLowsAsUnavailable() {
        double[] samples = {10.0, 12.0, 11.0, 10.5, 11.5};
        double[] scratch = new double[5];
        FrameTimeStatistics.Summary s = FrameTimeStatistics.summarizeInto(samples, 5, scratch, 20, 100);
        assertTrue(Double.isNaN(s.onePercentLowFps()));
        assertTrue(Double.isNaN(s.pointOnePercentLowFps()));

        var formatted = PerformanceHudFormatter.format(
                CompiliumConfigSnapshot.defaults(), s, 100.0, "CAIE: INACTIVE", "Opts: 0/8 active");
        assertTrue(formatted.lines()[0].contains("1% LOW --"));
    }

    @Test
    void lowPositiveFpsDoesNotRoundToZeroInAnyHudMode() {
        double[] samples = new double[1000];
        java.util.Arrays.fill(samples, 3474.0);
        var summary = FrameTimeStatistics.summarize(samples, samples.length);
        for (String mode : java.util.List.of("MINIMAL", "DETAILED", "ADVANCED")) {
            var values = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
            values.put("extras.hudMode", mode);
            var config = CompiliumConfigSnapshot.validated(2, 1, values, Map.of());
            var hud = PerformanceHudFormatter.format(config, summary, 0.29, "", "");
            assertTrue(hud.lines()[0].startsWith("0.29 FPS"), hud.lines()[0]);
            assertFalse(hud.lines()[0].contains("AVG 0 |"), hud.lines()[0]);
        }
    }

    @Test
    void positioningAndScalingClampWithinScreenBounds() {
        var topLeft = PerformanceHudConfig.computeAnchor(
                PerformanceHudConfig.Position.TOP_LEFT, 640, 360, 100, 40, 1.0, 6, 6);
        assertEquals(new PerformanceHudConfig.Anchor(6, 6), topLeft);

        var bottomRightScaled = PerformanceHudConfig.computeAnchor(
                PerformanceHudConfig.Position.BOTTOM_RIGHT, 640, 360, 100, 40, 1.5, 8, 10);
        // scaledW=150, scaledH=60 -> x=640-150-8=482, y=360-60-10=290
        assertEquals(new PerformanceHudConfig.Anchor(482, 290), bottomRightScaled);

        var clamped = PerformanceHudConfig.computeAnchor(
                PerformanceHudConfig.Position.TOP_RIGHT, 200, 100, 150, 80, 2.0, 10, 10);
        assertEquals(0, clamped.x());
        assertEquals(0, clamped.y());
    }

    @Test
    void formatterRespectsModesAndMinimalDisablesGraph() {
        double[] samples = new double[120];
        for (int i = 0; i < 120; i++) samples[i] = 10.0;
        FrameTimeStatistics.Summary s = FrameTimeStatistics.summarize(samples, 120);

        Map<String, Object> vals = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        vals.put("extras.hudMode", "MINIMAL");
        vals.put("extras.hudGraphVisible", true);
        CompiliumConfigSnapshot minimal = CompiliumConfigSnapshot.validated(2, 1L, vals, Map.of());
        var minHud = PerformanceHudFormatter.format(minimal, s, 100.0, "", "");
        assertFalse(minHud.showGraph(), "Graph must remain disabled in Minimal mode");
        assertEquals(1, minHud.lineCount());

        vals.put("extras.hudMode", "ADVANCED");
        CompiliumConfigSnapshot adv = CompiliumConfigSnapshot.validated(2, 2L, vals, Map.of());
        var advHud = PerformanceHudFormatter.format(adv, s, 100.0, "CAIE: MONITORING", "Opts: 3/8 active");
        assertTrue(advHud.showGraph());
        assertEquals(5, advHud.lineCount());
        assertTrue(java.util.Arrays.stream(advHud.lines()).anyMatch(line -> line != null && line.contains("HUD samples " + s.sampleCount())));
    }

    @Test
    void hudConfigValidationAndPersistenceWorkThroughConfigService(@TempDir Path dir) throws Exception {
        CompiliumConfigService service = CompiliumConfigService.openDirectory(dir);
        assertFalse(service.committed().fpsOverlayEnabled());

        var bad = service.beginEdit();
        bad.set("extras.hudTextColor", "NOT_HEX");
        assertThrows(CompiliumConfigSchema.ValidationException.class, bad::apply);
        bad.cancel();

        var badMode = service.beginEdit();
        badMode.set("extras.hudMode", "INVALID_MODE");
        assertThrows(CompiliumConfigSchema.ValidationException.class, badMode::apply);
        badMode.cancel();

        var edit = service.beginEdit();
        edit.set("extras.fpsOverlayEnabled", true);
        edit.set("extras.hudMode", "ADVANCED");
        edit.set("extras.hudPosition", "BOTTOM_RIGHT");
        edit.set("extras.hudScale", 1.25);
        edit.set("extras.hudUpdateIntervalMs", 500);
        edit.apply();

        CompiliumConfigService reopened = CompiliumConfigService.openDirectory(dir);
        assertTrue(reopened.committed().fpsOverlayEnabled());
        assertEquals("ADVANCED", reopened.committed().hudMode());
        assertEquals("BOTTOM_RIGHT", reopened.committed().hudPosition());
        assertEquals(1.25, reopened.committed().hudScale(), 1e-6);
        assertEquals(500, reopened.committed().hudUpdateIntervalMs());
    }

    @Test
    void diagnosticStateAppearsOnlyInAdvancedModeWhenPopulated() {
        double[] samples = new double[120];
        java.util.Arrays.fill(samples, 16.0);
        FrameTimeStatistics.Summary s = FrameTimeStatistics.summarize(samples, 120);

        CaieDiagnosticState populated = new CaieDiagnosticState(
                "ACTIVE", "entity_heavy", 0.84, "APPLY:PARTICLES", "low confidence", 1, "RETAIN", true);
        CaieDiagnosticState empty = CaieDiagnosticState.EMPTY;

        // MINIMAL must ignore diagnosticState completely
        Map<String, Object> vals = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        vals.put("extras.hudMode", "MINIMAL");
        var minSnap = CompiliumConfigSnapshot.validated(2, 1L, vals, Map.of());
        var minHud = PerformanceHudFormatter.format(minSnap, s, 62.5, "CAIE: ACTIVE", "Opts", "", "", "", populated);
        assertEquals(1, minHud.lineCount());
        assertFalse(minHud.lines()[0].contains("entity_heavy"));

        // DETAILED must remain untouched
        vals.put("extras.hudMode", "DETAILED");
        var detSnap = CompiliumConfigSnapshot.validated(2, 2L, vals, Map.of());
        var detBase = PerformanceHudFormatter.format(detSnap, s, 62.5, "CAIE: ACTIVE", "Opts", "", "", "", null);
        var detWithDiag = PerformanceHudFormatter.format(detSnap, s, 62.5, "CAIE: ACTIVE", "Opts", "", "", "", populated);
        assertEquals(detBase.lineCount(), detWithDiag.lineCount());
        assertArrayEquals(java.util.Arrays.copyOf(detBase.lines(), detBase.lineCount()),
                java.util.Arrays.copyOf(detWithDiag.lines(), detWithDiag.lineCount()));

        // ADVANCED omits empty diagnosticState (no clutter)
        vals.put("extras.hudMode", "ADVANCED");
        var advSnap = CompiliumConfigSnapshot.validated(2, 3L, vals, Map.of());
        var advBase = PerformanceHudFormatter.format(advSnap, s, 62.5, "CAIE: ACTIVE", "Opts: 3/8", "", "", "", null);
        var advEmpty = PerformanceHudFormatter.format(advSnap, s, 62.5, "CAIE: ACTIVE", "Opts: 3/8", "", "", "", empty);
        assertEquals(advBase.lineCount(), advEmpty.lineCount());

        // ADVANCED renders compact diagnostic line when populated
        var advPop = PerformanceHudFormatter.format(advSnap, s, 62.5, "CAIE: ACTIVE", "Opts: 3/8", "", "", "", populated);
        assertEquals(advBase.lineCount() + 1, advPop.lineCount());
        String joined = String.join("\n", java.util.Arrays.copyOf(advPop.lines(), advPop.lineCount()));
        assertTrue(joined.contains("entity_heavy"));
        assertTrue(joined.contains("84%"));
        assertTrue(joined.contains("low confidence"));
        assertTrue(joined.contains("susp 1"));
    }
}
