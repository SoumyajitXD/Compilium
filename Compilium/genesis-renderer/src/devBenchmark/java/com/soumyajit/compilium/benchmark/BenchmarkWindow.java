package com.soumyajit.compilium.benchmark;

/**
 * Immutable benchmark timing policy, kept free of Minecraft classes so invalid
 * JVM properties cannot produce an empty or negative measurement window.
 */
public record BenchmarkWindow(int warmupTicks, int measurementTicks) {
    public static final int DEFAULT_WARMUP_TICKS = 20 * 30;
    public static final int DEFAULT_MEASUREMENT_TICKS = 20 * 45;

    public BenchmarkWindow {
        if (warmupTicks < 0) throw new IllegalArgumentException("warmup ticks must not be negative");
        if (measurementTicks < 1) throw new IllegalArgumentException("measurement ticks must be positive");
    }

    /** Invalid command-line values fall back to the documented fixed window. */
    public static BenchmarkWindow fromProperties(int warmupTicks, int measurementTicks) {
        int safeWarmup = warmupTicks < 0 ? DEFAULT_WARMUP_TICKS : warmupTicks;
        int safeMeasurement = measurementTicks < 1 ? DEFAULT_MEASUREMENT_TICKS : measurementTicks;
        return new BenchmarkWindow(safeWarmup, safeMeasurement);
    }
}
