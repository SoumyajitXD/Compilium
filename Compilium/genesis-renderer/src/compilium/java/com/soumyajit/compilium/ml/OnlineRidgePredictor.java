package com.soumyajit.compilium.ml;

import java.util.Arrays;

/**
 * Online L2-regularized linear regression (ridge) trained with normalized SGD
 * and Huber loss for resistance to transient frame/tick spikes.
 *
 * <p>Objective per sample (z, y):
 * <pre>L(w, b) = Huber_delta((w^T z + b) - y) + (l2 / 2) * ||w||_2^2</pre>
 * Bias {@code b} is intentionally unregularized.
 */
public final class OnlineRidgePredictor {
    public static final double DEFAULT_LEARNING_RATE = 0.08;
    public static final double DEFAULT_MIN_LEARNING_RATE = 0.025;
    public static final double DEFAULT_L2 = 1e-3;
    public static final double DEFAULT_HUBER_DELTA = 6.0;
    public static final double DEFAULT_MAX_WEIGHT_NORM = 25.0;
    public static final double DEFAULT_ERROR_EWMA_ALPHA = 0.05;
    public static final int DEFAULT_WARMUP_SAMPLES = 20;

    private final int dimension;
    private final double baseLearningRate;
    private final double minLearningRate;
    private final double l2;
    private final double huberDelta;
    private final double maxWeightNorm;
    private final double errorAlpha;
    private final int warmupSamples;
    private final double minTarget;
    private final double maxTarget;

    private final double[] weights;
    private double bias;
    private boolean biasInitialized;

    private long updateCount;
    private long outlierUpdateCount;
    private double ewmaMae;
    private double ewmaMse;
    private double ewmaBias;
    private double ewmaTargetMean;
    private double ewmaTargetM2;
    private boolean errorInitialized;
    private int consecutiveNormalResiduals;
    private double lastPredicted;
    private double lastRawTarget;

    public OnlineRidgePredictor(int dimension) {
        this(
                dimension,
                DEFAULT_LEARNING_RATE,
                DEFAULT_MIN_LEARNING_RATE,
                DEFAULT_L2,
                DEFAULT_HUBER_DELTA,
                DEFAULT_MAX_WEIGHT_NORM,
                DEFAULT_ERROR_EWMA_ALPHA,
                DEFAULT_WARMUP_SAMPLES,
                0.1,
                1000.0
        );
    }

    public OnlineRidgePredictor(
            int dimension,
            double baseLearningRate,
            double minLearningRate,
            double l2,
            double huberDelta,
            double maxWeightNorm,
            double errorAlpha,
            int warmupSamples,
            double minTarget,
            double maxTarget
    ) {
        if (dimension <= 0) {
            throw new IllegalArgumentException("dimension must be > 0");
        }
        if (!(baseLearningRate > 0.0) || !Double.isFinite(baseLearningRate)) {
            throw new IllegalArgumentException("baseLearningRate must be > 0");
        }
        if (!(minLearningRate >= 0.0) || minLearningRate > baseLearningRate) {
            throw new IllegalArgumentException("minLearningRate must be in [0, baseLearningRate]");
        }
        if (!(l2 >= 0.0) || !Double.isFinite(l2)) {
            throw new IllegalArgumentException("l2 must be >= 0");
        }
        if (!(huberDelta > 0.0) || !Double.isFinite(huberDelta)) {
            throw new IllegalArgumentException("huberDelta must be > 0");
        }
        if (!(maxWeightNorm > 0.0) || !Double.isFinite(maxWeightNorm)) {
            throw new IllegalArgumentException("maxWeightNorm must be > 0");
        }
        if (!(errorAlpha > 0.0 && errorAlpha < 1.0)) {
            throw new IllegalArgumentException("errorAlpha must be in (0, 1)");
        }
        if (warmupSamples < 1) {
            throw new IllegalArgumentException("warmupSamples must be >= 1");
        }
        if (!(minTarget < maxTarget) || !Double.isFinite(minTarget) || !Double.isFinite(maxTarget)) {
            throw new IllegalArgumentException("invalid target bounds");
        }

        this.dimension = dimension;
        this.baseLearningRate = baseLearningRate;
        this.minLearningRate = minLearningRate;
        this.l2 = l2;
        this.huberDelta = huberDelta;
        this.maxWeightNorm = maxWeightNorm;
        this.errorAlpha = errorAlpha;
        this.warmupSamples = warmupSamples;
        this.minTarget = minTarget;
        this.maxTarget = maxTarget;
        this.weights = new double[dimension];
    }

    /**
     * Evaluates Huber loss for residual {@code r = yHat - y}.
     */
    public static double computeHuberLoss(double residual, double delta) {
        double absR = Math.abs(residual);
        if (absR <= delta) {
            return 0.5 * residual * residual;
        }
        return delta * (absR - 0.5 * delta);
    }

    /**
     * Evaluates derivative of Huber loss with respect to {@code yHat}.
     */
    public static double computeHuberGradient(double residual, double delta) {
        if (residual > delta) {
            return delta;
        }
        if (residual < -delta) {
            return -delta;
        }
        return residual;
    }

    /**
     * Evaluates the full regularized per-sample objective value (useful for tests & verification).
     */
    public double computeLoss(double[] z, double target) {
        double yHat = predictLinearUnclamped(z);
        double residual = yHat - target;
        double huber = computeHuberLoss(residual, huberDelta);
        double normSq = 0.0;
        for (int i = 0; i < dimension; i++) {
            normSq += weights[i] * weights[i];
        }
        return huber + 0.5 * l2 * normSq;
    }

    /**
     * Computes exact analytical gradients with respect to weights (written into {@code gradWOut})
     * and bias (returned). Does not mutate model parameters.
     */
    public double computeGradient(double[] z, double target, double[] gradWOut) {
        double yHat = predictLinearUnclamped(z);
        double gR = computeHuberGradient(yHat - target, huberDelta);
        for (int i = 0; i < dimension; i++) {
            gradWOut[i] = gR * z[i] + l2 * weights[i];
        }
        return gR;
    }

    /**
     * Raw unclamped linear dot product {@code w^T z + b}.
     */
    public double predictLinearUnclamped(double[] z) {
        double sum = bias;
        for (int i = 0; i < dimension; i++) {
            sum += weights[i] * z[i];
        }
        return sum;
    }

    /**
     * Predicts target value with cold-start fallback and output clamping.
     *
     * @param z                  normalized feature vector
     * @param fallbackBaselineMs baseline value used during cold start or invalid state
     */
    public double predict(double[] z, double fallbackBaselineMs) {
        if (z == null || z.length < dimension) {
            return clampTarget(Double.isFinite(fallbackBaselineMs) ? fallbackBaselineMs : minTarget);
        }
        double safeFallback = Double.isFinite(fallbackBaselineMs) ? fallbackBaselineMs : minTarget;
        if (!biasInitialized) {
            return clampTarget(safeFallback);
        }
        double rawPred = predictLinearUnclamped(z);
        if (!Double.isFinite(rawPred)) {
            return clampTarget(safeFallback);
        }
        double modelPred = clampTarget(rawPred);
        double blended;
        if (updateCount < warmupSamples) {
            // Smooth linear blend from baseline to learned model during warmup
            double alpha = (double) updateCount / (double) warmupSamples;
            blended = (1.0 - alpha) * safeFallback + alpha * modelPred;
        } else {
            blended = modelPred;
        }
        lastPredicted = clampTarget(blended);
        return lastPredicted;
    }

    /**
     * Performs one online Huber-regularized normalized SGD update on {@code (z, target)}.
     *
     * @return the residual {@code yHat - target} measured BEFORE the parameter update
     */
    public double update(double[] z, double target) {
        if (z == null || z.length < dimension || !Double.isFinite(target)) {
            return Double.NaN;
        }
        double clampedTarget = clampTarget(target);
        lastRawTarget = clampedTarget;

        // Verify all input features are finite
        double normSq = 0.0;
        for (int i = 0; i < dimension; i++) {
            double zi = z[i];
            if (!Double.isFinite(zi)) {
                return Double.NaN;
            }
            normSq += zi * zi;
        }

        if (!biasInitialized) {
            bias = clampedTarget;
            biasInitialized = true;
            updateTargetStats(clampedTarget);
            updateCount = 1L;
            lastPredicted = clampedTarget;
            return 0.0;
        }

        double yHat = predictLinearUnclamped(z);
        double residual = yHat - clampedTarget;
        double absErr = Math.abs(residual);

        // Track prequential error statistics (before update — leak-free)
        updateErrorStats(residual, absErr);
        updateTargetStats(clampedTarget);

        boolean spike = absErr > huberDelta;
        if (spike) {
            outlierUpdateCount++;
        }

        double gR = computeHuberGradient(residual, huberDelta);
        double effLr = Math.max(minLearningRate, baseLearningRate / (1.0 + 0.0004 * updateCount));
        double nlmsScale = 1.0 / (1.0 + (normSq / dimension));
        double step = effLr * nlmsScale;

        double wNormSq = 0.0;
        for (int i = 0; i < dimension; i++) {
            double gradW = gR * z[i] + l2 * weights[i];
            double nextW = weights[i] - step * gradW;
            if (!Double.isFinite(nextW)) {
                nextW = 0.0;
            }
            weights[i] = nextW;
            wNormSq += nextW * nextW;
        }

        // Enforce strict L2 weight norm ball so weights can never diverge
        double wNorm = Math.sqrt(wNormSq);
        if (wNorm > maxWeightNorm) {
            double scale = maxWeightNorm / wNorm;
            for (int i = 0; i < dimension; i++) {
                weights[i] *= scale;
            }
        }

        double nextBias = bias - step * gR;
        if (Double.isFinite(nextBias)) {
            bias = clampTarget(nextBias);
        }

        updateCount++;
        lastPredicted = clampTarget(yHat);
        return residual;
    }

    private void updateErrorStats(double residual, double absErr) {
        // Huberize error statistics so a single-frame shock cannot poison ewmaMse for a minute.
        double maxErr = huberDelta * 1.5;
        double boundedAbsErr = Math.min(absErr, maxErr);
        double boundedResidual = Math.max(-maxErr, Math.min(maxErr, residual));
        double boundedSqErr = boundedResidual * boundedResidual;
        if (absErr <= huberDelta) {
            consecutiveNormalResiduals++;
        } else {
            consecutiveNormalResiduals = 0;
        }
        if (!errorInitialized) {
            ewmaMae = boundedAbsErr;
            ewmaMse = boundedSqErr;
            ewmaBias = boundedResidual;
            errorInitialized = true;
        } else {
            // Recover faster once consecutive post-shock residuals return to normal.
            double alpha = (consecutiveNormalResiduals >= 3 && boundedSqErr < ewmaMse * 0.5)
                    ? Math.min(0.25, errorAlpha * 4.0)
                    : errorAlpha;
            double oneMinus = 1.0 - alpha;
            ewmaMae = oneMinus * ewmaMae + alpha * boundedAbsErr;
            ewmaMse = oneMinus * ewmaMse + alpha * boundedSqErr;
            ewmaBias = oneMinus * ewmaBias + alpha * boundedResidual;
        }
    }

    private void updateTargetStats(double target) {
        if (updateCount == 0L) {
            ewmaTargetMean = target;
            ewmaTargetM2 = 0.0;
        } else {
            double delta = target - ewmaTargetMean;
            double nextMean = ewmaTargetMean + errorAlpha * delta;
            double delta2 = target - nextMean;
            ewmaTargetMean = nextMean;
            ewmaTargetM2 = Math.max(0.0, (1.0 - errorAlpha) * (ewmaTargetM2 + errorAlpha * delta * delta2));
        }
    }

    /**
     * Calibrated prediction confidence in [0, 1] combining warmup maturity,
     * feature in-distribution distance (RMS z-score), residual stability, and outlier flag.
     */
    public double computeConfidence(double rmsZ, boolean isOutlier) {
        if (updateCount < 2L || !biasInitialized) {
            return 0.0;
        }
        double warmupFactor = Math.min(1.0, (double) updateCount / (double) warmupSamples);

        double safeRmsZ = Double.isFinite(rmsZ) ? Math.max(0.0, rmsZ) : 10.0;
        double oodExcess = Math.max(0.0, safeRmsZ - 1.5);
        double inDistFactor = Math.exp(-0.20 * oodExcess * oodExcess);

        double rmse = getEwmaRmse();
        double scaleRef = Math.max(4.0, Math.abs(ewmaTargetMean));
        double relRmse = rmse / scaleRef;
        double stabilityFactor = 1.0 / (1.0 + 4.5 * relRmse * relRmse);

        // Additional penalty when residual error approaches or exceeds target variability
        double targetStd = Math.sqrt(ewmaTargetM2);
        if (targetStd > 0.5) {
            double noiseRatio = rmse / targetStd;
            if (noiseRatio > 0.75) {
                stabilityFactor *= Math.max(0.35, 1.0 - 0.5 * (noiseRatio - 0.75));
            }
        }

        double outlierFactor = isOutlier ? 0.45 : 1.0;
        double conf = warmupFactor * inDistFactor * stabilityFactor * outlierFactor;
        if (!Double.isFinite(conf)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, conf));
    }

    /**
     * Resets all learned parameters and error statistics.
     */
    public void reset() {
        Arrays.fill(weights, 0.0);
        bias = 0.0;
        biasInitialized = false;
        updateCount = 0L;
        outlierUpdateCount = 0L;
        ewmaMae = 0.0;
        ewmaMse = 0.0;
        ewmaBias = 0.0;
        ewmaTargetMean = 0.0;
        ewmaTargetM2 = 0.0;
        errorInitialized = false;
        consecutiveNormalResiduals = 0;
        lastPredicted = 0.0;
        lastRawTarget = 0.0;
    }

    /**
     * Soft reset preserving coarse learned structure while re-entering partial warmup
     * and dampening weights after a major rendering regime change.
     */
    public void softReset() {
        for (int i = 0; i < dimension; i++) {
            weights[i] *= 0.5;
        }
        updateCount = Math.min(updateCount, Math.max(1L, warmupSamples / 2L));
        errorInitialized = false;
        consecutiveNormalResiduals = 0;
        ewmaMae = 0.0;
        ewmaMse = 0.0;
        ewmaBias = 0.0;
    }

    private double clampTarget(double v) {
        if (!Double.isFinite(v)) {
            return minTarget;
        }
        if (v < minTarget) {
            return minTarget;
        }
        return Math.min(v, maxTarget);
    }

    public int getDimension() {
        return dimension;
    }

    public double getWeight(int index) {
        return weights[index];
    }

    public double getBias() {
        return bias;
    }

    public void setWeight(int index, double value) {
        this.weights[index] = value;
    }

    public void setBias(double value) {
        this.bias = value;
        this.biasInitialized = true;
    }

    public double getWeightNorm() {
        double sumSq = 0.0;
        for (int i = 0; i < dimension; i++) {
            sumSq += weights[i] * weights[i];
        }
        return Math.sqrt(sumSq);
    }

    public long getUpdateCount() {
        return updateCount;
    }

    public long getOutlierUpdateCount() {
        return outlierUpdateCount;
    }

    public boolean isWarmupComplete() {
        return updateCount >= warmupSamples;
    }

    public double getEwmaMae() {
        return ewmaMae;
    }

    public double getEwmaRmse() {
        return Math.sqrt(Math.max(0.0, ewmaMse));
    }

    public double getEwmaBias() {
        return ewmaBias;
    }

    public double getLastPredicted() {
        return lastPredicted;
    }

    public double getLastRawTarget() {
        return lastRawTarget;
    }

    public double getHuberDelta() {
        return huberDelta;
    }

    public double getL2() {
        return l2;
    }

    public long estimatedMemoryBytes() {
        // Object (16) + weights array (16 + dim*8) + ref (8) + scalars (~168)
        return 192L + (16L + (long) dimension * 8L);
    }
}
