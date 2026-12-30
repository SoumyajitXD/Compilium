package com.soumyajit.compilium.ml;

import java.util.Arrays;

/**
 * Online feature normalizer using Welford cold-start initialization followed by
 * robust EWMA Welford-style mean/variance tracking, z-score scaling,
 * NaN/Inf/bounds rejection, and winsorization (outlier clamping).
 */
public final class FeatureNormalizer {
    public static final double DEFAULT_ALPHA = 0.02;
    public static final double DEFAULT_MIN_VARIANCE = 1e-4;
    public static final double DEFAULT_CLIP_Z = 5.0;
    public static final int DEFAULT_WARMUP_COUNT = 16;

    private final int dimension;
    private final double alpha;
    private final double minVariance;
    private final double clipZ;
    private final int warmupCount;

    private final double[] mean;
    private final double[] m2;
    private final double[] variance;
    private final double[] minBounds;
    private final double[] maxBounds;

    private long count;
    private long rejectedCount;
    private long outlierCount;
    private boolean lastOutlier;
    private double lastRmsZ;

    public FeatureNormalizer(int dimension) {
        this(dimension, DEFAULT_ALPHA, DEFAULT_MIN_VARIANCE, DEFAULT_CLIP_Z, DEFAULT_WARMUP_COUNT);
    }

    public FeatureNormalizer(
            int dimension,
            double alpha,
            double minVariance,
            double clipZ,
            int warmupCount
    ) {
        if (dimension <= 0) {
            throw new IllegalArgumentException("dimension must be > 0");
        }
        if (!(alpha > 0.0 && alpha < 1.0)) {
            throw new IllegalArgumentException("alpha must be in (0, 1)");
        }
        if (!(minVariance > 0.0) || !Double.isFinite(minVariance)) {
            throw new IllegalArgumentException("minVariance must be finite and > 0");
        }
        if (!(clipZ > 0.0) || !Double.isFinite(clipZ)) {
            throw new IllegalArgumentException("clipZ must be finite and > 0");
        }
        if (warmupCount < 1) {
            throw new IllegalArgumentException("warmupCount must be >= 1");
        }

        this.dimension = dimension;
        this.alpha = alpha;
        this.minVariance = minVariance;
        this.clipZ = clipZ;
        this.warmupCount = warmupCount;

        this.mean = new double[dimension];
        this.m2 = new double[dimension];
        this.variance = new double[dimension];
        this.minBounds = new double[dimension];
        this.maxBounds = new double[dimension];
        Arrays.fill(this.variance, 1.0);
        Arrays.fill(this.minBounds, -1e6);
        Arrays.fill(this.maxBounds, 1e6);
    }

    /**
     * Sets hard validity domain bounds for a feature slot.
     * Inputs outside [min, max] are rejected without corrupting statistics.
     */
    public void setBounds(int index, double min, double max) {
        if (index < 0 || index >= dimension) {
            throw new IndexOutOfBoundsException("feature index " + index);
        }
        if (!Double.isFinite(min) || !Double.isFinite(max) || min > max) {
            throw new IllegalArgumentException("invalid bounds [" + min + ", " + max + "]");
        }
        this.minBounds[index] = min;
        this.maxBounds[index] = max;
    }

    /**
     * Configures standard non-negative / bounded domain limits for client features.
     */
    public static FeatureNormalizer createClientNormalizer() {
        FeatureNormalizer n = new FeatureNormalizer(
                FeatureVector.CLIENT_FEATURE_COUNT, 0.02, 1e-3, 5.0, 16);
        n.setBounds(FeatureVector.IDX_FRAME_TIME_MS, 0.0, 5000.0);
        n.setBounds(FeatureVector.IDX_FRAME_EWMA_MS, 0.0, 5000.0);
        n.setBounds(FeatureVector.IDX_FRAME_SPREAD_MS, 0.0, 5000.0);
        n.setBounds(FeatureVector.IDX_CHUNK_ACTIVITY, 0.0, 100.0);
        n.setBounds(FeatureVector.IDX_ENTITY_PRESSURE, 0.0, 100.0);
        n.setBounds(FeatureVector.IDX_PARTICLE_PRESSURE, 0.0, 100.0);
        n.setBounds(FeatureVector.IDX_GUI_OPEN, 0.0, 1.0);
        n.setBounds(FeatureVector.IDX_HEAP_PRESSURE, 0.0, 1.0);
        n.setBounds(FeatureVector.IDX_GC_PAUSE_MS, 0.0, 10000.0);
        n.setBounds(FeatureVector.IDX_SHADER_ACTIVE, 0.0, 1.0);
        n.setBounds(FeatureVector.IDX_SERVER_TICK_RATIO, 0.0, 100.0);
        n.setBounds(FeatureVector.IDX_FRAME_DELTA_MS, -5000.0, 5000.0);
        return n;
    }

    /**
     * Configures standard domain limits for isolated server tick features.
     */
    public static FeatureNormalizer createServerNormalizer() {
        FeatureNormalizer n = new FeatureNormalizer(
                FeatureVector.SERVER_FEATURE_COUNT, 0.03, 1e-3, 5.0, 12);
        n.setBounds(FeatureVector.SRV_IDX_TICK_TIME_MS, 0.0, 10000.0);
        n.setBounds(FeatureVector.SRV_IDX_TICK_EWMA_MS, 0.0, 10000.0);
        n.setBounds(FeatureVector.SRV_IDX_TICK_SPREAD_MS, 0.0, 10000.0);
        n.setBounds(FeatureVector.SRV_IDX_ENTITY_PRESSURE, 0.0, 100.0);
        n.setBounds(FeatureVector.SRV_IDX_CHUNK_PRESSURE, 0.0, 100.0);
        n.setBounds(FeatureVector.SRV_IDX_HEAP_PRESSURE, 0.0, 1.0);
        return n;
    }

    /**
     * Checks finiteness and hard domain bounds for all features.
     */
    public boolean isValidInput(double[] raw) {
        if (raw == null || raw.length < dimension) {
            return false;
        }
        for (int i = 0; i < dimension; i++) {
            double v = raw[i];
            if (!Double.isFinite(v) || v < minBounds[i] || v > maxBounds[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Normalizes {@code raw} into {@code out} using z-score scaling with winsorization.
     *
     * @param raw         input feature values (length >= dimension)
     * @param out         reusable output buffer (length >= dimension)
     * @param updateStats whether to incorporate this valid sample into running statistics
     * @return {@code true} if input was valid and normalized; {@code false} if rejected
     */
    public boolean normalize(double[] raw, double[] out, boolean updateStats) {
        if (out == null || out.length < dimension || !isValidInput(raw)) {
            rejectedCount++;
            lastOutlier = false;
            lastRmsZ = 0.0;
            return false;
        }

        boolean outlier = false;
        double sumSqZ = 0.0;
        boolean warm = count >= warmupCount;

        for (int i = 0; i < dimension; i++) {
            double x = raw[i];
            double z;
            if (count == 0) {
                z = 0.0;
            } else {
                double std = Math.sqrt(Math.max(variance[i], minVariance));
                z = (x - mean[i]) / std;
            }
            if (!Double.isFinite(z)) {
                z = 0.0;
            }
            if (warm && Math.abs(z) > clipZ) {
                outlier = true;
            }
            double clampedZ = clamp(z, -clipZ, clipZ);
            out[i] = clampedZ;
            sumSqZ += z * z;
        }

        // Cap rmsZ smoothly to prevent Infinity when raw features jump dramatically
        double rawRmsZ = Math.sqrt(sumSqZ / dimension);
        lastRmsZ = Math.min(rawRmsZ, clipZ * 2.0);
        lastOutlier = outlier;
        if (outlier) {
            outlierCount++;
        }

        if (updateStats) {
            updateStatistics(raw, warm);
        }

        return true;
    }

    private void updateStatistics(double[] raw, boolean warm) {
        long nextCount = count + 1L;
        if (!warm) {
            double invN = 1.0 / (double) nextCount;
            for (int i = 0; i < dimension; i++) {
                double x = raw[i];
                double delta = x - mean[i];
                double nextMean = mean[i] + delta * invN;
                double delta2 = x - nextMean;
                double nextM2 = m2[i] + delta * delta2;
                double nextVar = nextCount > 1L
                        ? Math.max(nextM2 / (double) (nextCount - 1L), minVariance)
                        : 1.0;
                if (Double.isFinite(nextMean) && Double.isFinite(nextVar)) {
                    mean[i] = nextMean;
                    m2[i] = Math.max(0.0, nextM2);
                    variance[i] = nextVar;
                }
            }
        } else {
            double oneMinusAlpha = 1.0 - alpha;
            for (int i = 0; i < dimension; i++) {
                double std = Math.sqrt(Math.max(variance[i], minVariance));
                // Soft winsorization protects running mean/variance from single-frame spikes
                // while still tracking sustained regime shifts.
                double maxShift = clipZ * std;
                double xUpd = mean[i] + clamp(raw[i] - mean[i], -maxShift, maxShift);
                double delta = xUpd - mean[i];
                double nextMean = mean[i] + alpha * delta;
                double delta2 = xUpd - nextMean;
                double nextVar = oneMinusAlpha * (variance[i] + alpha * delta * delta2);
                nextVar = Math.max(nextVar, minVariance);
                if (Double.isFinite(nextMean) && Double.isFinite(nextVar)) {
                    mean[i] = nextMean;
                    variance[i] = nextVar;
                }
            }
        }
        count = nextCount;
    }

    /**
     * Full reset of all learned statistics and counters.
     */
    public void reset() {
        Arrays.fill(mean, 0.0);
        Arrays.fill(m2, 0.0);
        Arrays.fill(variance, 1.0);
        count = 0L;
        rejectedCount = 0L;
        outlierCount = 0L;
        lastOutlier = false;
        lastRmsZ = 0.0;
    }

    /**
     * Soft reset on regime changes (e.g., dimension/shader change) so the normalizer
     * quickly re-centers without retaining stale tight variance.
     */
    public void softReset() {
        count = Math.min(count, Math.max(1L, warmupCount / 2L));
        for (int i = 0; i < dimension; i++) {
            variance[i] = Math.max(variance[i] * 2.0, 1.0);
            m2[i] = variance[i] * Math.max(1L, count - 1L);
        }
        lastOutlier = false;
        lastRmsZ = 0.0;
    }

    private static double clamp(double v, double lo, double hi) {
        if (v < lo) {
            return lo;
        }
        return Math.min(v, hi);
    }

    public int getDimension() {
        return dimension;
    }

    public long getCount() {
        return count;
    }

    public long getRejectedCount() {
        return rejectedCount;
    }

    public long getOutlierCount() {
        return outlierCount;
    }

    public boolean isWarmupComplete() {
        return count >= warmupCount;
    }

    public boolean isLastOutlier() {
        return lastOutlier;
    }

    public double getLastRmsZ() {
        return lastRmsZ;
    }

    public double getMean(int index) {
        return mean[index];
    }

    public double getVariance(int index) {
        return variance[index];
    }

    public double getStd(int index) {
        return Math.sqrt(Math.max(variance[index], minVariance));
    }

    public double getClipZ() {
        return clipZ;
    }

    public long estimatedMemoryBytes() {
        // Object (16) + 5 arrays (5 * (16 + dim*8)) + 5 array refs (40) + scalars (~64)
        return 120L + 5L * (16L + (long) dimension * 8L);
    }
}
