package com.soumyajit.compilium.server;

/**
 * Pure-Java advisory payload decoupled from ML implementation classes so
 * {@link ServerCaieEngine} can consume predictions from {@code ServerCamlPredictor}
 * (or any other provider) without compile-time coupling.
 */
public record ServerAdvisory(
        boolean available,
        boolean inWarmup,
        boolean outlier,
        boolean sustainedOverload,
        boolean transientSpike,
        double predictedMspt,
        double predictedPressureRatio,
        double deltaTrendMs,
        double confidence,
        String categoryName,
        double categoryConfidence
) {
    /** Singleton unavailable advisory used when no ML prediction is attached or active. */
    public static final ServerAdvisory NONE = new ServerAdvisory(
            false,
            true,
            false,
            false,
            false,
            0.0,
            0.0,
            0.0,
            0.0,
            "UNKNOWN",
            0.0
    );

    public ServerAdvisory {
        predictedMspt = sanitizeNonNegative(predictedMspt);
        predictedPressureRatio = sanitizeNonNegative(predictedPressureRatio);
        deltaTrendMs = Double.isFinite(deltaTrendMs) ? deltaTrendMs : 0.0;
        confidence = clamp01(confidence);
        categoryName = (categoryName == null || categoryName.isBlank()) ? "UNKNOWN" : categoryName;
        categoryConfidence = clamp01(categoryConfidence);
    }

    /** Creates an available advisory with sanitized numeric bounds. */
    public static ServerAdvisory of(
            boolean inWarmup,
            boolean outlier,
            boolean sustainedOverload,
            boolean transientSpike,
            double predictedMspt,
            double predictedPressureRatio,
            double deltaTrendMs,
            double confidence,
            String categoryName,
            double categoryConfidence
    ) {
        return new ServerAdvisory(
                true,
                inWarmup,
                outlier,
                sustainedOverload,
                transientSpike,
                predictedMspt,
                predictedPressureRatio,
                deltaTrendMs,
                confidence,
                categoryName,
                categoryConfidence
        );
    }

    /** Returns true when this advisory is available, past warmup, and meets the confidence gate. */
    public boolean isActionable(double minConfidence) {
        double threshold = Double.isFinite(minConfidence) ? clamp01(minConfidence) : 0.5;
        return available && !inWarmup && confidence >= threshold;
    }

    /**
     * Hook invoked by {@link ServerCaieEngine} when server adaptive learning is enabled.
     * Implementations should write into {@code out} without allocating on the hot path.
     */
    @FunctionalInterface
    public interface AdvisoryUpdater {
        /**
         * Updates {@code out} for the current server tick.
         *
         * @return {@code true} if a valid prediction was written to {@code out};
         *         {@code false} if no advisory is available for this tick.
         */
        boolean update(
                double tickMs,
                double ewmaMspt,
                double spreadMspt,
                double entityPressure,
                double chunkPressure,
                double heapRatio,
                Mutable out
        );
    }

    /**
     * Reusable mutable advisory holder for zero-allocation hot-path updates.
     */
    public static final class Mutable {
        private boolean available;
        private boolean inWarmup = true;
        private boolean outlier;
        private boolean sustainedOverload;
        private boolean transientSpike;
        private double predictedMspt;
        private double predictedPressureRatio;
        private double deltaTrendMs;
        private double confidence;
        private String categoryName = "UNKNOWN";
        private double categoryConfidence;

        public Mutable() {
            reset();
        }

        public void reset() {
            this.available = false;
            this.inWarmup = true;
            this.outlier = false;
            this.sustainedOverload = false;
            this.transientSpike = false;
            this.predictedMspt = 0.0;
            this.predictedPressureRatio = 0.0;
            this.deltaTrendMs = 0.0;
            this.confidence = 0.0;
            this.categoryName = "UNKNOWN";
            this.categoryConfidence = 0.0;
        }

        public void fill(
                boolean available,
                boolean inWarmup,
                boolean outlier,
                boolean sustainedOverload,
                boolean transientSpike,
                double predictedMspt,
                double predictedPressureRatio,
                double deltaTrendMs,
                double confidence,
                String categoryName,
                double categoryConfidence
        ) {
            this.available = available;
            this.inWarmup = inWarmup;
            this.outlier = outlier;
            this.sustainedOverload = sustainedOverload;
            this.transientSpike = transientSpike;
            this.predictedMspt = sanitizeNonNegative(predictedMspt);
            this.predictedPressureRatio = sanitizeNonNegative(predictedPressureRatio);
            this.deltaTrendMs = Double.isFinite(deltaTrendMs) ? deltaTrendMs : 0.0;
            this.confidence = clamp01(confidence);
            this.categoryName = (categoryName == null || categoryName.isBlank()) ? "UNKNOWN" : categoryName;
            this.categoryConfidence = clamp01(categoryConfidence);
        }

        public void copyFrom(ServerAdvisory advisory) {
            if (advisory == null) {
                reset();
                return;
            }
            fill(
                    advisory.available(),
                    advisory.inWarmup(),
                    advisory.outlier(),
                    advisory.sustainedOverload(),
                    advisory.transientSpike(),
                    advisory.predictedMspt(),
                    advisory.predictedPressureRatio(),
                    advisory.deltaTrendMs(),
                    advisory.confidence(),
                    advisory.categoryName(),
                    advisory.categoryConfidence()
            );
        }

        public ServerAdvisory toImmutable() {
            if (!available) {
                return NONE;
            }
            return new ServerAdvisory(
                    true,
                    inWarmup,
                    outlier,
                    sustainedOverload,
                    transientSpike,
                    predictedMspt,
                    predictedPressureRatio,
                    deltaTrendMs,
                    confidence,
                    categoryName,
                    categoryConfidence
            );
        }

        public boolean isAvailable() { return available; }
        public boolean isInWarmup() { return inWarmup; }
        public boolean isOutlier() { return outlier; }
        public boolean isSustainedOverload() { return sustainedOverload; }
        public boolean isTransientSpike() { return transientSpike; }
        public double getPredictedMspt() { return predictedMspt; }
        public double getPredictedPressureRatio() { return predictedPressureRatio; }
        public double getDeltaTrendMs() { return deltaTrendMs; }
        public double getConfidence() { return confidence; }
        public String getCategoryName() { return categoryName; }
        public double getCategoryConfidence() { return categoryConfidence; }

        public boolean isActionable(double minConfidence) {
            double threshold = Double.isFinite(minConfidence) ? clamp01(minConfidence) : 0.5;
            return available && !inWarmup && confidence >= threshold;
        }
    }

    private static double sanitizeNonNegative(double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            return 0.0;
        }
        return value;
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }
}
