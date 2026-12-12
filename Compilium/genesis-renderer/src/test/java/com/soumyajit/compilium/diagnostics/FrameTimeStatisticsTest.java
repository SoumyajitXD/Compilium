package com.soumyajit.compilium.diagnostics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrameTimeStatisticsTest {
    @Test void calculatesStablePercentiles() {
        var summary = FrameTimeStatistics.summarize(new double[] { 20, 10, 30, 40, 50 }, 5);
        assertEquals(30, summary.medianMs());
        assertTrue(Double.isNaN(summary.p95Ms()));
        assertTrue(Double.isNaN(summary.p99Ms()));
    }
    @Test void rejectsInvalidCounts() {
        assertThrows(IllegalArgumentException.class, () -> FrameTimeStatistics.summarize(new double[2], 0));
        assertThrows(IllegalArgumentException.class, () -> FrameTimeStatistics.summarize(new double[2], 3));
    }
    @Test void rejectsInvalidMeasurementsAndUsesEvenMedian() {
        assertEquals(15, FrameTimeStatistics.summarize(new double[] { 10, 20 }, 2).medianMs());
        assertThrows(IllegalArgumentException.class, () -> FrameTimeStatistics.summarize(new double[] { Double.NaN }, 1));
        assertThrows(IllegalArgumentException.class, () -> FrameTimeStatistics.summarize(new double[] { 0 }, 1));
    }
    @Test void acceptsNegativeNanoTimeOriginsAndSkipsNonpositiveIntervals() {
        var recorder = new FrameTimeRecorder(4);
        recorder.recordNanos(-20_000_000L);
        recorder.recordNanos(-10_000_000L);
        recorder.recordNanos(-10_000_000L);
        recorder.recordNanos(-11_000_000L);
        recorder.recordNanos(-1_000_000L);
        assertArrayEquals(new double[] { 10.0, 9.0 }, recorder.snapshot(), 1e-6);
    }
    @Test void recorderIsBounded() {
        var recorder = new FrameTimeRecorder(2);
        recorder.recordNanos(100); recorder.recordNanos(200); recorder.recordNanos(300); recorder.recordNanos(400);
        assertEquals(2, recorder.sampleCount());
    }
    @Test void resetStartsANewRecordingWithoutIncludingThePause() {
        var recorder = new FrameTimeRecorder(2);
        recorder.recordNanos(100); recorder.recordNanos(200);
        recorder.reset();
        assertEquals(0, recorder.sampleCount());
        recorder.recordNanos(1_000_000_000L);
        assertEquals(0, recorder.sampleCount());
        recorder.recordNanos(1_010_000_000L);
        assertArrayEquals(new double[] { 10.0 }, recorder.snapshot(), 0.00001);
    }
}
