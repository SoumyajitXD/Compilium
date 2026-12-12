package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkloadTelemetryTest {
    @Test void reportsNearestRankAndStableVariance() {
        WorkloadTelemetry t = new WorkloadTelemetry(100);
        for (int i = 1; i <= 100; i++) assertTrue(t.record(i));
        var s = t.snapshot();
        assertEquals(100, s.samples()); assertEquals(50.5, s.meanMs(), 1e-9);
        assertEquals(95, s.p95Ms()); assertEquals(99, s.p99Ms());
        assertEquals(833.25, s.varianceMs2(), 1e-9); assertTrue(s.sufficient());
    }
    @Test void ringWrapAndResetDoNotIncludeOldSamples() {
        WorkloadTelemetry t = new WorkloadTelemetry(60);
        for (int i = 0; i < 60; i++) t.record(10);
        for (int i = 0; i < 60; i++) t.record(20);
        assertEquals(20, t.snapshot().meanMs());
        t.reset(); assertEquals(0, t.snapshot().samples());
        t.record(30); assertEquals(30, t.snapshot().meanMs());
    }
    @Test void invalidDataReducesMeasurementQuality() {
        WorkloadTelemetry t = new WorkloadTelemetry(60);
        for (int i = 0; i < 60; i++) t.record(16);
        for (int i = 0; i < 7; i++) assertFalse(t.record(Double.NaN));
        assertFalse(t.snapshot().sufficient());
        assertThrows(IllegalArgumentException.class, () -> new WorkloadTelemetry(59));
    }
    @Test void reportsUncertainSignalsWithoutGuessingCpuOrGpu() {
        WorkloadTelemetry t = new WorkloadTelemetry(100);
        for (int i = 0; i < 98; i++) t.record(16);
        t.record(100); t.record(100);
        var s = t.snapshot();
        assertEquals(.02, s.stutterFraction());
        assertEquals(WorkloadClassifier.Kind.UNKNOWN, WorkloadClassifier.classify(s, 10, 100, 0).kind());
        assertEquals(WorkloadClassifier.Kind.MEMORY, WorkloadClassifier.classify(s, 90, 100, 0).kind());
        assertEquals(WorkloadClassifier.Kind.GARBAGE_COLLECTION, WorkloadClassifier.classify(s, 10, 100, 1).kind());
        assertEquals(WorkloadClassifier.Kind.MIXED, WorkloadClassifier.classify(s, 90, 100, 1).kind());
        assertEquals(WorkloadClassifier.Kind.UNKNOWN, WorkloadClassifier.classify(s, 101, 100, -1).kind());
    }
    @Test void insufficientSamplesAreUnknown() {
        WorkloadTelemetry t = new WorkloadTelemetry(60); t.record(100);
        assertEquals(WorkloadClassifier.Kind.UNKNOWN, WorkloadClassifier.classify(t.snapshot(), 100, 100, 1).kind());
    }
}
