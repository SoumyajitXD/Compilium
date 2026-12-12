package com.soumyajit.compilium.caie;

/**
 * Lightweight, render-thread-confined overhead tracker for CAIE 2.0 hot paths.
 * Records cumulative nanoseconds, call counts, and EMA tick cost with zero heap allocations.
 */
public final class CaieOverheadTracker {
    private static final double EMA_ALPHA = 0.10;

    public record Snapshot(
            long featureExtractNanos,
            long forecastNanos,
            long banditNanos,
            long controllerTickNanos,
            long totalCaieNanos,
            long tickCount,
            long lastTickNanos,
            double emaTickMicros
    ) { }

    private long featureExtractNanos;
    private long featureExtractCount;
    private long forecastNanos;
    private long forecastCount;
    private long banditNanos;
    private long banditCount;
    private long controllerTickNanos;
    private long totalCaieNanos;
    private long tickCount;
    private long lastTickNanos;
    private double emaTickMicros;

    public void recordFeatureExtract(long nanos) {
        long clamped = clampNanos(nanos);
        featureExtractNanos += clamped;
        featureExtractCount++;
        totalCaieNanos += clamped;
    }

    public void recordForecast(long nanos) {
        long clamped = clampNanos(nanos);
        forecastNanos += clamped;
        forecastCount++;
        totalCaieNanos += clamped;
    }

    public void recordBandit(long nanos) {
        long clamped = clampNanos(nanos);
        banditNanos += clamped;
        banditCount++;
        totalCaieNanos += clamped;
    }

    public void recordControllerTick(long nanos) {
        long clamped = clampNanos(nanos);
        controllerTickNanos += clamped;
        totalCaieNanos += clamped;
        updateTickMetrics(clamped);
    }

    /** Records a complete CAIE tick broken down by subsystem without double-counting totalCaieNanos. */
    public void recordFullTick(long featureNanos, long forecastNanos, long banditNanos, long controllerNanos) {
        long f = clampNanos(featureNanos);
        long fc = clampNanos(forecastNanos);
        long b = clampNanos(banditNanos);
        long c = clampNanos(controllerNanos);

        if (f > 0) {
            featureExtractNanos += f;
            featureExtractCount++;
        }
        if (fc > 0) {
            forecastNanos += fc;
            forecastCount++;
        }
        if (b > 0) {
            banditNanos += b;
            banditCount++;
        }
        controllerTickNanos += c;

        long tickTotal = f + fc + b + c;
        totalCaieNanos += tickTotal;
        updateTickMetrics(tickTotal);
    }

    private void updateTickMetrics(long tickNanos) {
        lastTickNanos = tickNanos;
        double micros = tickNanos / 1_000.0;
        emaTickMicros = tickCount == 0 ? micros : emaTickMicros + EMA_ALPHA * (micros - emaTickMicros);
        tickCount++;
    }

    public long featureExtractNanos() { return featureExtractNanos; }
    public long featureExtractCount() { return featureExtractCount; }
    public long forecastNanos() { return forecastNanos; }
    public long forecastCount() { return forecastCount; }
    public long banditNanos() { return banditNanos; }
    public long banditCount() { return banditCount; }
    public long controllerTickNanos() { return controllerTickNanos; }
    public long totalCaieNanos() { return totalCaieNanos; }
    public long tickCount() { return tickCount; }
    public long lastTickNanos() { return lastTickNanos; }
    public double emaTickMicros() { return emaTickMicros; }

    public double meanTickMicros() {
        return tickCount == 0 ? 0.0 : (totalCaieNanos / 1_000.0) / tickCount;
    }

    public Snapshot snapshot() {
        return new Snapshot(
                featureExtractNanos,
                forecastNanos,
                banditNanos,
                controllerTickNanos,
                totalCaieNanos,
                tickCount,
                lastTickNanos,
                emaTickMicros
        );
    }

    public void reset() {
        featureExtractNanos = 0L;
        featureExtractCount = 0L;
        forecastNanos = 0L;
        forecastCount = 0L;
        banditNanos = 0L;
        banditCount = 0L;
        controllerTickNanos = 0L;
        totalCaieNanos = 0L;
        tickCount = 0L;
        lastTickNanos = 0L;
        emaTickMicros = 0.0;
    }

    private static long clampNanos(long nanos) {
        return Math.max(0L, nanos);
    }
}
