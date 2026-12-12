package com.soumyajit.compilium.diagnostics;

import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class Dev19PerformanceHudTest {
    @Test
    void rollingTimeWindowCopiesOnlyRecentSamples() {
        FrameTimeRecorder recorder = new FrameTimeRecorder(32);
        long t = 100_000_000_000L;
        recorder.recordNanos(t); // anchor
        // 10 samples 1 second apart (from t+1s to t+10s), then 5 samples at t+20s..t+24s
        for (int i = 1; i <= 10; i++) {
            recorder.recordNanos(t + i * 1_000_000_000L);
        }
        long now = t + 24_000_000_000L;
        for (int i = 20; i <= 24; i++) {
            recorder.recordNanos(t + i * 1_000_000_000L);
        }
        double[] dest = new double[32];
        // Cutoff for 15s relative to t+24s is t+9s -> samples at 9, 10, 20, 21, 22, 23, 24 = 7 samples
        int count = recorder.copyWithinSeconds(15, now, dest);
        assertEquals(7, count);
    }

    @Test
    void formatterIncludesRamAndHonestGpuUnavailable() {
        Map<String, Object> map = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        map.put("extras.hudMode", "ADVANCED");
        map.put("extras.hudDisplayMetrics", "ON");
        map.put("extras.hudShowProfile", true);
        CompiliumConfigSnapshot snap = CompiliumConfigSnapshot.validated(CompiliumConfigSchema.CURRENT_SCHEMA_VERSION, 1L, map, Map.of());

        FrameTimeStatistics.Summary summary = new FrameTimeStatistics.Summary(
                120, 10.0, 100.0, 95.0, 10.5, 10.0, 14.0, 16.0, 18.0, 20.0, 62.0, 50.0);
        PerformanceHudFormatter.FormattedHud hud = PerformanceHudFormatter.format(snap, summary, "CAIE: IDLE", "Opts: 2/8");

        String joined = String.join("\n", java.util.Arrays.copyOf(hud.lines(), hud.lineCount()));
        assertTrue(joined.contains("MIN 50"));
        assertTrue(joined.contains("Profile: BALANCED"));
        assertTrue(joined.contains("MEM "));
        assertTrue(joined.contains("GPU: N/A (unsupported)"));
    }
}
