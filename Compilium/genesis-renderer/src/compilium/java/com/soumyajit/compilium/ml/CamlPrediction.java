package com.soumyajit.compilium.ml;

/**
 * Reusable mutable output holder filled by {@link CamlEngine} and {@link ServerCamlPredictor}.
 * Supports zero-allocation prediction on frame/tick hot paths.
 */
public final class CamlPrediction {
    private double predictedTimeMs;
    private double predictedPressureRatio;
    private double deltaTrendMs;
    private double confidence;
    private WorkloadCategory category = WorkloadCategory.UNKNOWN;
    private double categoryConfidence;
    private boolean inWarmup = true;
    private boolean outlier;
    private boolean valid;
    private boolean sustainedOverload;
    private boolean transientSpike;

    public CamlPrediction() {
        resetInvalid();
    }

    public void resetInvalid() {
        this.predictedTimeMs = 0.0;
        this.predictedPressureRatio = 0.0;
        this.deltaTrendMs = 0.0;
        this.confidence = 0.0;
        this.category = WorkloadCategory.UNKNOWN;
        this.categoryConfidence = 0.0;
        this.inWarmup = true;
        this.outlier = false;
        this.valid = false;
        this.sustainedOverload = false;
        this.transientSpike = false;
    }

    public void fill(
            double predictedTimeMs,
            double predictedPressureRatio,
            double deltaTrendMs,
            double confidence,
            WorkloadCategory category,
            double categoryConfidence,
            boolean inWarmup,
            boolean outlier,
            boolean valid,
            boolean sustainedOverload,
            boolean transientSpike
    ) {
        this.predictedTimeMs = predictedTimeMs;
        this.predictedPressureRatio = predictedPressureRatio;
        this.deltaTrendMs = deltaTrendMs;
        this.confidence = clamp01(confidence);
        this.category = category != null ? category : WorkloadCategory.UNKNOWN;
        this.categoryConfidence = clamp01(categoryConfidence);
        this.inWarmup = inWarmup;
        this.outlier = outlier;
        this.valid = valid;
        this.sustainedOverload = sustainedOverload;
        this.transientSpike = transientSpike;
    }

    public void copyFrom(CamlPrediction other) {
        this.predictedTimeMs = other.predictedTimeMs;
        this.predictedPressureRatio = other.predictedPressureRatio;
        this.deltaTrendMs = other.deltaTrendMs;
        this.confidence = other.confidence;
        this.category = other.category;
        this.categoryConfidence = other.categoryConfidence;
        this.inWarmup = other.inWarmup;
        this.outlier = other.outlier;
        this.valid = other.valid;
        this.sustainedOverload = other.sustainedOverload;
        this.transientSpike = other.transientSpike;
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        if (v < 0.0) {
            return 0.0;
        }
        return Math.min(v, 1.0);
    }

    public double getPredictedTimeMs() {
        return predictedTimeMs;
    }

    public double getPredictedPressureRatio() {
        return predictedPressureRatio;
    }

    public double getDeltaTrendMs() {
        return deltaTrendMs;
    }

    public double getConfidence() {
        return confidence;
    }

    public WorkloadCategory getCategory() {
        return category;
    }

    public double getCategoryConfidence() {
        return categoryConfidence;
    }

    public boolean isInWarmup() {
        return inWarmup;
    }

    public boolean isOutlier() {
        return outlier;
    }

    public boolean isValid() {
        return valid;
    }

    public boolean isSustainedOverload() {
        return sustainedOverload;
    }

    public boolean isTransientSpike() {
        return transientSpike;
    }

    public long estimatedMemoryBytes() {
        // Object header (16) + 4 doubles (32) + 1 ref (8) + 5 booleans padded (8)
        return 64L;
    }
}
