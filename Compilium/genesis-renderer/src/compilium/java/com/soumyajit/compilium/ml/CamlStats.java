package com.soumyajit.compilium.ml;

/**
 * Reusable read-only snapshot holder for CAML introspection metrics.
 * Avoids allocation when polling diagnostics.
 */
public final class CamlStats {
    private long observationCount;
    private long updateCount;
    private long rejectedCount;
    private long outlierCount;
    private boolean warmupComplete;
    private double ewmaMae;
    private double ewmaRmse;
    private double ewmaBias;
    private double weightNorm;
    private double lastRawTargetMs;
    private double lastPredictedMs;
    private long estimatedMemoryBytes;

    public void fill(
            long observationCount,
            long updateCount,
            long rejectedCount,
            long outlierCount,
            boolean warmupComplete,
            double ewmaMae,
            double ewmaRmse,
            double ewmaBias,
            double weightNorm,
            double lastRawTargetMs,
            double lastPredictedMs,
            long estimatedMemoryBytes
    ) {
        this.observationCount = observationCount;
        this.updateCount = updateCount;
        this.rejectedCount = rejectedCount;
        this.outlierCount = outlierCount;
        this.warmupComplete = warmupComplete;
        this.ewmaMae = ewmaMae;
        this.ewmaRmse = ewmaRmse;
        this.ewmaBias = ewmaBias;
        this.weightNorm = weightNorm;
        this.lastRawTargetMs = lastRawTargetMs;
        this.lastPredictedMs = lastPredictedMs;
        this.estimatedMemoryBytes = estimatedMemoryBytes;
    }

    public long getObservationCount() {
        return observationCount;
    }

    public long getUpdateCount() {
        return updateCount;
    }

    public long getRejectedCount() {
        return rejectedCount;
    }

    public long getOutlierCount() {
        return outlierCount;
    }

    public boolean isWarmupComplete() {
        return warmupComplete;
    }

    public double getEwmaMae() {
        return ewmaMae;
    }

    public double getEwmaRmse() {
        return ewmaRmse;
    }

    public double getEwmaBias() {
        return ewmaBias;
    }

    public double getWeightNorm() {
        return weightNorm;
    }

    public double getLastRawTargetMs() {
        return lastRawTargetMs;
    }

    public double getLastPredictedMs() {
        return lastPredictedMs;
    }

    public long getEstimatedMemoryBytes() {
        return estimatedMemoryBytes;
    }

    public long estimatedMemoryBytes() {
        // Object header (16) + 5 longs (40) + 6 doubles (48) + 1 boolean padded (8)
        return 112L;
    }
}
