package com.soumyajit.compilium.diagnostics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrameRateWindowTest {
    @Test void constantRatesAndStaleData() {
        for (int fps : new int[]{30, 60, 120, 240, 500}) {
            FrameTimeRecorder r = new FrameTimeRecorder(2048);
            long step = Math.round(1_000_000_000.0 / fps);
            for (int i = 0; i <= fps * 2; i++) r.recordNanos(i * step);
            long now = fps * 2L * step;
            assertEquals(fps, r.windowedFps(now, 1_000_000_000L), .02);
            assertTrue(Double.isNaN(r.windowedFps(now + 2_000_000_000L, 1_000_000_000L)));
        }
    }
    @Test void alternatingFramesUseElapsedTimeAndRejectDuplicates() {
        FrameTimeRecorder r = new FrameTimeRecorder(256);
        long now = 1_000_000_000L;
        r.recordNanos(now);
        for (int i = 0; i < 100; i++) { now += (i % 2 == 0 ? 5 : 25) * 1_000_000L; r.recordNanos(now); }
        assertEquals(66.67, r.windowedFps(now, 1_000_000_000L), 1.0);
        int count = r.sampleCount();
        assertTrue(Double.isNaN(r.recordNanos(now)));
        assertTrue(Double.isNaN(r.recordNanos(now - 10)));
        assertEquals(count, r.sampleCount());
        assertEquals(10.0, r.recordNanos(now + 10_000_000), 1e-9);
        r.reset();
        assertTrue(Double.isNaN(r.windowedFps(now, 1_000_000_000L)));
    }
    @Test void oneLongIntervalIsNotEnough() {
        FrameTimeRecorder r = new FrameTimeRecorder(8);
        r.recordNanos(0);
        r.recordNanos(600_000_000L);
        assertTrue(Double.isNaN(r.windowedFps(600_000_000L, 1_000_000_000L)));
        r.markDiscontinuity();
        assertEquals(0, r.sampleCount());
    }
    @Test void verySlowFramesBecomeAvailableAfterWarmup() {
        FrameTimeRecorder r = new FrameTimeRecorder(8);
        r.recordNanos(0);
        r.recordNanos(2_000_000_000L);
        assertTrue(Double.isNaN(r.windowedFps(2_000_000_000L, 1_000_000_000L)));
        r.recordNanos(4_000_000_000L);
        assertEquals(0.5, r.windowedFps(4_000_000_000L, 1_000_000_000L), 1e-9);
        assertTrue(Double.isNaN(r.windowedFps(5_000_000_001L, 1_000_000_000L)));
    }
    @Test void fullRingCanReportVeryHighFrameRate() {
        FrameTimeRecorder r = new FrameTimeRecorder(8192);
        for (int i = 0; i <= 8192; i++) r.recordNanos(i * 50_000L);
        assertEquals(20_000, r.windowedFps(8192L * 50_000L, 1_000_000_000L), 1e-6);
    }
    @Test void lifecycleDiscontinuityDoesNotBridgeOldAndNewFrames() {
        FrameTimeRecorder r = new FrameTimeRecorder(256);
        long now = 1_000_000_000L;
        r.recordNanos(now);
        for (int i = 0; i < 60; i++) r.recordNanos(now += 10_000_000L);
        assertEquals(100.0, r.windowedFps(now, 1_000_000_000L), 1e-9);
        r.markDiscontinuity();
        now += 10_000_000_000L;
        assertTrue(Double.isNaN(r.recordNanos(now)));
        assertTrue(Double.isNaN(r.windowedFps(now, 1_000_000_000L)));
        for (int i = 0; i < 40; i++) r.recordNanos(now += 20_000_000L);
        assertEquals(40, r.sampleCount());
        assertEquals(50.0, r.windowedFps(now, 1_000_000_000L), 1e-9);
    }
    @Test void percentileMinimumsAreEnforced() {
        double[] data = new double[1000];
        java.util.Arrays.fill(data, 10.0);
        assertTrue(Double.isNaN(FrameTimeStatistics.summarize(data, 19).p95Ms()));
        assertEquals(10.0, FrameTimeStatistics.summarize(data, 20).p95Ms());
        assertTrue(Double.isNaN(FrameTimeStatistics.summarize(data, 99).p99Ms()));
        assertEquals(10.0, FrameTimeStatistics.summarize(data, 100).p99Ms());
        assertTrue(Double.isNaN(FrameTimeStatistics.summarize(data, 99).onePercentLowFps()));
        assertEquals(100.0, FrameTimeStatistics.summarize(data, 100).onePercentLowFps());
        assertTrue(Double.isNaN(FrameTimeStatistics.summarize(data, 999).pointOnePercentLowFps()));
        assertEquals(100.0, FrameTimeStatistics.summarize(data, 1000).pointOnePercentLowFps());
    }
    @Test void knownStallAndSlowFractions() {
        double[] data = new double[1000];
        java.util.Arrays.fill(data, 10.0);
        for (int i = 990; i < 999; i++) data[i] = 20.0;
        data[999] = 50.0;
        var summary = FrameTimeStatistics.summarize(data, data.length);
        assertEquals(10.0, summary.p95Ms());
        assertEquals(10.0, summary.p99Ms());
        assertEquals(50.0, summary.worstMs());
        assertEquals(1000.0 / 23.0, summary.onePercentLowFps(), 1e-9);
        assertEquals(20.0, summary.pointOnePercentLowFps(), 1e-9);
        assertEquals(1_000_000.0 / 10130.0, summary.averageFps(), 1e-9);
    }
    @Test void evictsOldIntervalsAndConvergesAfterCapChange() {
        FrameTimeRecorder r = new FrameTimeRecorder(4096);
        long now = 2_000_000_000L;
        r.recordNanos(now);
        for (int i = 0; i < 120; i++) { now += 16_666_667L; r.recordNanos(now); }
        assertEquals(60, r.windowedFps(now, 1_000_000_000L), .01);
        for (int i = 0; i < 121; i++) { now += 8_333_333L; r.recordNanos(now); }
        assertEquals(120, r.windowedFps(now, 1_000_000_000L), .01);
        double[] recent = new double[4096];
        int count = r.copyWithinSeconds(1, now, recent);
        for (int i = 0; i < count; i++) assertEquals(8.333333, recent[i], .000001);
    }
    @Test void readFrequencyDoesNotChangeMeasurementsAndLargeOriginsAreSafe() {
        FrameTimeRecorder a = new FrameTimeRecorder(4096);
        FrameTimeRecorder b = new FrameTimeRecorder(4096);
        long now = Long.MAX_VALUE - 20_000_000_000L;
        a.recordNanos(now); b.recordNanos(now);
        for (int i = 0; i < 500; i++) {
            now += 10_000_000L;
            a.recordNanos(now); b.recordNanos(now);
            a.windowedFps(now, 1_000_000_000L);
        }
        assertEquals(100.0, a.windowedFps(now, 1_000_000_000L), 1e-9);
        assertEquals(a.windowedFps(now, 1_000_000_000L), b.windowedFps(now, 1_000_000_000L));
        assertArrayEquals(a.snapshot(), b.snapshot());
    }
}
