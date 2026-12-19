package com.soumyajit.compilium.caie;

import java.util.Arrays;

/**
 * Allocation-conscious runtime feature pipeline for CAIE.
 * Computes bounded rolling frame-time statistics, tail latency, MAD, stutter rate,
 * and normalized workload features without per-frame heap allocations.
 */
public final class FeaturePipeline {
    public static final int FEATURE_COUNT = 8;

    public record Features(
            int sampleCount,
            double meanMs,
            double p95Ms,
            double p99Ms,
            double madMs,
            double trendMs,
            double stutterRate,
            double particleRate,
            double entityLoad,
            double blockEntityLoad,
            double motionIntensity,
            double heapFraction,
            long gcDelta,
            boolean shadersActive,
            double confidence,
            double[] normalizedVector
    ) {
        public boolean sufficient() {
            return sampleCount >= 30 && Double.isFinite(meanMs) && confidence > 0.0;
        }
    }

    /**
     * Mutable zero-allocation view of the latest extracted features.
     * Reused across calls to {@link #extractInto} and {@link #extractMutable}.
     */
    public static final class MutableFeatures {
        private int sampleCount;
        private double meanMs = Double.NaN;
        private double p95Ms = Double.NaN;
        private double p99Ms = Double.NaN;
        private double madMs = Double.NaN;
        private double trendMs;
        private double stutterRate;
        private double particleRate;
        private double entityLoad;
        private double blockEntityLoad;
        private double motionIntensity;
        private double heapFraction;
        private long gcDelta;
        private boolean shadersActive;
        private double confidence;
        private final double[] normalizedVector;

        private MutableFeatures(double[] normalizedVector) {
            this.normalizedVector = normalizedVector;
        }

        public int sampleCount() { return sampleCount; }
        public double meanMs() { return meanMs; }
        public double p95Ms() { return p95Ms; }
        public double p99Ms() { return p99Ms; }
        public double madMs() { return madMs; }
        public double trendMs() { return trendMs; }
        public double stutterRate() { return stutterRate; }
        public double particleRate() { return particleRate; }
        public double entityLoad() { return entityLoad; }
        public double blockEntityLoad() { return blockEntityLoad; }
        public double motionIntensity() { return motionIntensity; }
        public double heapFraction() { return heapFraction; }
        public long gcDelta() { return gcDelta; }
        public boolean shadersActive() { return shadersActive; }
        public double confidence() { return confidence; }
        public double[] normalizedVector() { return normalizedVector; }

        public boolean sufficient() {
            return sampleCount >= 30 && Double.isFinite(meanMs) && confidence > 0.0;
        }

        public Features toFeatures() {
            return new Features(sampleCount, meanMs, p95Ms, p99Ms, madMs, trendMs, stutterRate,
                    particleRate, entityLoad, blockEntityLoad, motionIntensity, heapFraction,
                    gcDelta, shadersActive, confidence, Arrays.copyOf(normalizedVector, FEATURE_COUNT));
        }

        private Features toFeaturesWithVector(double[] vec) {
            return new Features(sampleCount, meanMs, p95Ms, p99Ms, madMs, trendMs, stutterRate,
                    particleRate, entityLoad, blockEntityLoad, motionIntensity, heapFraction,
                    gcDelta, shadersActive, confidence, vec);
        }

        private void setEmpty(double particleRate, int entityCount, int blockEntityCount,
                              double motionIntensity, double heapFraction, long gcDelta, boolean shadersActive) {
            this.sampleCount = 0;
            this.meanMs = Double.NaN;
            this.p95Ms = Double.NaN;
            this.p99Ms = Double.NaN;
            this.madMs = Double.NaN;
            this.trendMs = 0.0;
            this.stutterRate = 0.0;
            this.particleRate = particleRate;
            this.entityLoad = entityCount;
            this.blockEntityLoad = blockEntityCount;
            this.motionIntensity = motionIntensity;
            this.heapFraction = heapFraction;
            this.gcDelta = gcDelta;
            this.shadersActive = shadersActive;
            this.confidence = 0.0;
            Arrays.fill(this.normalizedVector, 0.0);
        }
    }

    private final double[] ring;
    private final double[] scratch;
    private final double[] normalizedBuffer = new double[FEATURE_COUNT];
    private final MutableFeatures mutableView = new MutableFeatures(normalizedBuffer);
    private int head;
    private int count;
    private double emaMean;
    private double emaPrev;
    private boolean emaInitialized;

    public FeaturePipeline(int capacity) {
        if (capacity < 32 || capacity > 2048) {
            throw new IllegalArgumentException("capacity must be between 32 and 2048");
        }
        this.ring = new double[capacity];
        this.scratch = new double[capacity];
    }

    /** Keep the published view valid until the next extraction. */
    public void beginWindow() {
        head = count = 0;
        emaInitialized = false;
    }

    public boolean recordFrame(double frameMs) {
        if (!Double.isFinite(frameMs) || frameMs <= 0.0 || frameMs > 10_000.0) {
            return false;
        }
        ring[head] = frameMs;
        head = (head + 1) % ring.length;
        if (count < ring.length) {
            count++;
        }
        if (!emaInitialized) {
            emaMean = frameMs;
            emaPrev = frameMs;
            emaInitialized = true;
        } else {
            emaPrev = emaMean;
            emaMean += 0.10 * (frameMs - emaMean);
        }
        return true;
    }

    /** Returns the internal reusable normalized feature buffer (length {@link #FEATURE_COUNT}). */
    public double[] latestVector() {
        return normalizedBuffer;
    }

    /** Returns the internal reusable mutable feature view updated by {@link #extractInto} and {@link #extractMutable}. */
    public MutableFeatures latestFeatures() {
        return mutableView;
    }

    /**
     * Allocation-free feature extraction writing normalized features into {@code outVector}
     * (must have length >= {@link #FEATURE_COUNT}) and updating the internal {@link MutableFeatures} view.
     */
    public MutableFeatures extractInto(
            double targetMs,
            double particleRate,
            int entityCount,
            int blockEntityCount,
            double motionIntensity,
            double heapFraction,
            long gcDelta,
            boolean shadersActive,
            double observationConfidence,
            double[] outVector
    ) {
        if (outVector == null || outVector.length < FEATURE_COUNT) {
            throw new IllegalArgumentException("outVector must have length >= " + FEATURE_COUNT);
        }
        computeInto(targetMs, particleRate, entityCount, blockEntityCount, motionIntensity,
                heapFraction, gcDelta, shadersActive, observationConfidence, outVector);
        return mutableView;
    }

    /**
     * Allocation-free feature extraction writing into the pipeline's internal buffer.
     */
    public MutableFeatures extractMutable(
            double targetMs,
            double particleRate,
            int entityCount,
            int blockEntityCount,
            double motionIntensity,
            double heapFraction,
            long gcDelta,
            boolean shadersActive,
            double observationConfidence
    ) {
        computeInto(targetMs, particleRate, entityCount, blockEntityCount, motionIntensity,
                heapFraction, gcDelta, shadersActive, observationConfidence, normalizedBuffer);
        return mutableView;
    }

    public Features extract(
            double targetMs,
            double particleRate,
            int entityCount,
            int blockEntityCount,
            double motionIntensity,
            double heapFraction,
            long gcDelta,
            boolean shadersActive,
            double observationConfidence
    ) {
        double[] vec = new double[FEATURE_COUNT];
        computeInto(targetMs, particleRate, entityCount, blockEntityCount, motionIntensity,
                heapFraction, gcDelta, shadersActive, observationConfidence, vec);
        return mutableView.toFeaturesWithVector(vec);
    }

    private void computeInto(
            double targetMs,
            double particleRate,
            int entityCount,
            int blockEntityCount,
            double motionIntensity,
            double heapFraction,
            long gcDelta,
            boolean shadersActive,
            double observationConfidence,
            double[] outVector
    ) {
        if (count == 0) {
            mutableView.setEmpty(particleRate, entityCount, blockEntityCount, motionIntensity,
                    heapFraction, gcDelta, shadersActive);
            if (outVector != normalizedBuffer) {
                Arrays.fill(outVector, 0, FEATURE_COUNT, 0.0);
            }
            return;
        }
        System.arraycopy(ring, 0, scratch, 0, count);
        Arrays.sort(scratch, 0, count);

        double sum = 0.0;
        int stutters = 0;
        double stutterThreshold = Math.max(25.0, targetMs * 1.65);
        for (int i = 0; i < count; i++) {
            double v = scratch[i];
            sum += v;
            if (v > stutterThreshold) {
                stutters++;
            }
        }
        double mean = sum / count;
        double median = scratch[count / 2];
        double p95 = scratch[Math.min(count - 1, (int) Math.floor(0.95 * (count - 1)))];
        double p99 = scratch[Math.min(count - 1, (int) Math.floor(0.99 * (count - 1)))];

        double mad = medianAbsoluteDeviation(scratch, count, median);

        double trend = emaInitialized ? (emaMean - emaPrev) : 0.0;
        double stutterRate = (double) stutters / count;
        double safeTarget = Math.max(1.0, targetMs);

        outVector[0] = clamp01(mean / (safeTarget * 2.0));
        outVector[1] = clamp01((p95 - mean) / Math.max(1.0, mean));
        outVector[2] = clamp01(stutterRate * 4.0);
        outVector[3] = clamp01(motionIntensity);
        outVector[4] = clamp01(particleRate / 200.0);
        outVector[5] = clamp01(entityCount / 250.0);
        outVector[6] = clamp01(heapFraction);
        outVector[7] = shadersActive ? 1.0 : 0.0;

        if (outVector != normalizedBuffer) {
            System.arraycopy(outVector, 0, normalizedBuffer, 0, FEATURE_COUNT);
        }

        double conf = Math.min(1.0, (double) count / 60.0) * Math.max(0.0, Math.min(1.0, observationConfidence));
        mutableView.sampleCount = count;
        mutableView.meanMs = mean;
        mutableView.p95Ms = p95;
        mutableView.p99Ms = p99;
        mutableView.madMs = mad;
        mutableView.trendMs = trend;
        mutableView.stutterRate = stutterRate;
        mutableView.particleRate = particleRate;
        mutableView.entityLoad = entityCount;
        mutableView.blockEntityLoad = blockEntityCount;
        mutableView.motionIntensity = motionIntensity;
        mutableView.heapFraction = heapFraction;
        mutableView.gcDelta = gcDelta;
        mutableView.shadersActive = shadersActive;
        mutableView.confidence = conf;
    }

    private static double medianAbsoluteDeviation(double[] sorted, int size, double median) {
        // Deviations increase moving out from the median in either direction.
        // Merge just far enough to read the same upper median as a full second sort.
        int left = size / 2 - 1;
        int right = size / 2;
        double deviation = 0.0;
        for (int rank = 0; rank <= size / 2; rank++) {
            double lower = left >= 0 ? median - sorted[left] : Double.POSITIVE_INFINITY;
            double upper = right < size ? sorted[right] - median : Double.POSITIVE_INFINITY;
            if (lower < upper) {
                deviation = lower;
                left--;
            } else {
                deviation = upper;
                right++;
            }
        }
        return deviation;
    }

    public void reset() {
        head = 0;
        count = 0;
        emaMean = 0.0;
        emaPrev = 0.0;
        emaInitialized = false;
        mutableView.setEmpty(0.0, 0, 0, 0.0, 0.0, 0L, false);
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) return 0.0;
        return Math.max(0.0, Math.min(1.0, v));
    }
}
