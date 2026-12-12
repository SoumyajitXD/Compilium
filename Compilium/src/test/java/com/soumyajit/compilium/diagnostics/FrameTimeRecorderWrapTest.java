package com.soumyajit.compilium.diagnostics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FrameTimeRecorderWrapTest {
    @Test
    void snapshotPreservesChronologicalOrderAfterWrapAround() {
        FrameTimeRecorder recorder = new FrameTimeRecorder(3);
        recorder.recordNanos(1_000_000L);
        recorder.recordNanos(11_000_000L); // 10 ms
        recorder.recordNanos(31_000_000L); // 20 ms
        recorder.recordNanos(61_000_000L); // 30 ms
        recorder.recordNanos(101_000_000L); // 40 ms (evicts 10 ms)
        assertEquals(3, recorder.sampleCount());
        assertArrayEquals(new double[] { 20.0, 30.0, 40.0 }, recorder.snapshot(), 1e-6);
    }
}
