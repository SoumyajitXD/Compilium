package com.soumyajit.compilium.benchmark;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BenchmarkWindowTest {
    @Test void acceptsAnImmediateWarmupButRequiresARealMeasurementWindow() {
        assertEquals(new BenchmarkWindow(0, 1), BenchmarkWindow.fromProperties(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new BenchmarkWindow(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new BenchmarkWindow(0, 0));
    }

    @Test void invalidJvmValuesUseTheDocumentedDefaults() {
        assertEquals(new BenchmarkWindow(BenchmarkWindow.DEFAULT_WARMUP_TICKS, BenchmarkWindow.DEFAULT_MEASUREMENT_TICKS),
            BenchmarkWindow.fromProperties(-1, 0));
    }
}
