package com.soumyajit.compilium.ml;

import java.util.Arrays;

/**
 * Lightweight online multiclass softmax logistic regression classifier.
 * Uses L2 regularization, per-class weight norm clamping, max-logit subtraction
 * for numerical stability, and zero steady-state allocations.
 */
public final class OnlineWorkloadClassifier implements WorkloadClassifier {
    public static final double DEFAULT_LEARNING_RATE = 0.12;
    public static final double DEFAULT_L2 = 2e-3;
    public static final double DEFAULT_MAX_CLASS_NORM = 8.0;
    public static final int DEFAULT_WARMUP_SAMPLES = 24;

    private final int numClasses;
    private final int numFeatures;
    private final double learningRate;
    private final double l2;
    private final double maxClassNorm;
    private final int warmupSamples;

    private final double[] weights; // flattened [numClasses * numFeatures]
    private final double[] biases;
    private final double[] logits;
    private final double[] probs;

    private long trainCount;
    private double lastConfidence;
    private WorkloadCategory lastCategory = WorkloadCategory.UNKNOWN;

    public OnlineWorkloadClassifier(int numFeatures) {
        this(numFeatures, DEFAULT_LEARNING_RATE, DEFAULT_L2, DEFAULT_MAX_CLASS_NORM, DEFAULT_WARMUP_SAMPLES);
    }

    public OnlineWorkloadClassifier(
            int numFeatures,
            double learningRate,
            double l2,
            double maxClassNorm,
            int warmupSamples
    ) {
        if (numFeatures <= 0) {
            throw new IllegalArgumentException("numFeatures must be > 0");
        }
        if (!(learningRate > 0.0) || !Double.isFinite(learningRate)) {
            throw new IllegalArgumentException("learningRate must be > 0");
        }
        if (!(l2 >= 0.0) || !Double.isFinite(l2)) {
            throw new IllegalArgumentException("l2 must be >= 0");
        }
        if (!(maxClassNorm > 0.0) || !Double.isFinite(maxClassNorm)) {
            throw new IllegalArgumentException("maxClassNorm must be > 0");
        }
        this.numClasses = WorkloadCategory.COUNT;
        this.numFeatures = numFeatures;
        this.learningRate = learningRate;
        this.l2 = l2;
        this.maxClassNorm = maxClassNorm;
        this.warmupSamples = Math.max(1, warmupSamples);

        this.weights = new double[numClasses * numFeatures];
        this.biases = new double[numClasses];
        this.logits = new double[numClasses];
        this.probs = new double[numClasses];
    }

    @Override
    public WorkloadCategory classify(
            FeatureVector features,
            double[] normalizedFeatures,
            double targetBudgetMs,
            double[] probsOut
    ) {
        if (normalizedFeatures == null || normalizedFeatures.length < numFeatures) {
            lastConfidence = 0.0;
            lastCategory = WorkloadCategory.UNKNOWN;
            if (probsOut != null && probsOut.length >= numClasses) {
                Arrays.fill(probsOut, 0, numClasses, 0.0);
                probsOut[WorkloadCategory.UNKNOWN.ordinal()] = 1.0;
            }
            return WorkloadCategory.UNKNOWN;
        }

        if (!computeSoftmax(normalizedFeatures)) {
            lastConfidence = 0.0;
            lastCategory = WorkloadCategory.UNKNOWN;
            return WorkloadCategory.UNKNOWN;
        }

        int bestIdx = 0;
        double bestProb = probs[0];
        for (int k = 1; k < numClasses; k++) {
            if (probs[k] > bestProb) {
                bestProb = probs[k];
                bestIdx = k;
            }
        }

        if (probsOut != null && probsOut.length >= numClasses) {
            System.arraycopy(probs, 0, probsOut, 0, numClasses);
        }

        double warmupFactor = Math.min(1.0, (double) trainCount / (double) warmupSamples);
        lastConfidence = bestProb * warmupFactor;
        lastCategory = trainCount == 0L ? WorkloadCategory.UNKNOWN : WorkloadCategory.fromOrdinal(bestIdx);
        return lastCategory;
    }

    /**
     * Performs one online L2-regularized cross-entropy SGD step.
     */
    public boolean train(double[] normalizedFeatures, WorkloadCategory label) {
        if (normalizedFeatures == null || normalizedFeatures.length < numFeatures
                || label == null || label == WorkloadCategory.UNKNOWN) {
            return false;
        }
        if (!computeSoftmax(normalizedFeatures)) {
            return false;
        }

        int targetIdx = label.ordinal();
        double normSq = 0.0;
        for (int j = 0; j < numFeatures; j++) {
            normSq += normalizedFeatures[j] * normalizedFeatures[j];
        }
        double effLr = learningRate / (1.0 + 0.1 * (normSq / numFeatures));

        for (int k = 0; k < numClasses; k++) {
            double gradLogit = probs[k] - (k == targetIdx ? 1.0 : 0.0);
            int rowOffset = k * numFeatures;
            double classNormSq = 0.0;
            for (int j = 0; j < numFeatures; j++) {
                double w = weights[rowOffset + j];
                double nextW = w - effLr * (gradLogit * normalizedFeatures[j] + l2 * w);
                if (!Double.isFinite(nextW)) {
                    nextW = 0.0;
                }
                weights[rowOffset + j] = nextW;
                classNormSq += nextW * nextW;
            }
            double classNorm = Math.sqrt(classNormSq);
            if (classNorm > maxClassNorm) {
                double scale = maxClassNorm / classNorm;
                for (int j = 0; j < numFeatures; j++) {
                    weights[rowOffset + j] *= scale;
                }
            }
            double nextB = biases[k] - effLr * gradLogit;
            if (Double.isFinite(nextB)) {
                biases[k] = Math.max(-10.0, Math.min(10.0, nextB));
            }
        }
        trainCount++;
        return true;
    }

    /**
     * Conservative pseudo-label distillation step using high-confidence heuristic labels.
     */
    public boolean trainPseudoLabel(
            FeatureVector raw,
            double[] normalizedFeatures,
            double targetBudgetMs,
            HeuristicWorkloadClassifier teacher
    ) {
        if (teacher == null) {
            return false;
        }
        WorkloadCategory pseudo = teacher.classify(raw, normalizedFeatures, targetBudgetMs, null);
        if (pseudo == WorkloadCategory.UNKNOWN || teacher.getLastConfidence() < 0.72) {
            return false;
        }
        return train(normalizedFeatures, pseudo);
    }

    private boolean computeSoftmax(double[] z) {
        double maxLogit = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < numClasses; k++) {
            int rowOffset = k * numFeatures;
            double dot = biases[k];
            for (int j = 0; j < numFeatures; j++) {
                double zj = z[j];
                if (!Double.isFinite(zj)) {
                    return false;
                }
                dot += weights[rowOffset + j] * zj;
            }
            if (!Double.isFinite(dot)) {
                return false;
            }
            logits[k] = dot;
            if (dot > maxLogit) {
                maxLogit = dot;
            }
        }

        double sumExp = 0.0;
        for (int k = 0; k < numClasses; k++) {
            double e = Math.exp(Math.max(-60.0, logits[k] - maxLogit));
            probs[k] = e;
            sumExp += e;
        }
        if (!(sumExp > 0.0) || !Double.isFinite(sumExp)) {
            return false;
        }
        double invSum = 1.0 / sumExp;
        for (int k = 0; k < numClasses; k++) {
            probs[k] *= invSum;
        }
        return true;
    }

    public boolean isWarmupComplete() {
        return trainCount >= warmupSamples;
    }

    public long getTrainCount() {
        return trainCount;
    }

    public double getProbability(WorkloadCategory category) {
        if (category == null) {
            return 0.0;
        }
        return probs[category.ordinal()];
    }

    @Override
    public double getLastConfidence() {
        return lastConfidence;
    }

    @Override
    public void reset() {
        Arrays.fill(weights, 0.0);
        Arrays.fill(biases, 0.0);
        Arrays.fill(logits, 0.0);
        Arrays.fill(probs, 0.0);
        trainCount = 0L;
        lastConfidence = 0.0;
        lastCategory = WorkloadCategory.UNKNOWN;
    }

    public void softReset() {
        for (int i = 0; i < weights.length; i++) {
            weights[i] *= 0.7;
        }
        trainCount = Math.min(trainCount, warmupSamples / 2L);
    }

    @Override
    public long estimatedMemoryBytes() {
        long arrayBytes = (16L + (long) weights.length * 8L)
                + (16L + (long) biases.length * 8L)
                + (16L + (long) logits.length * 8L)
                + (16L + (long) probs.length * 8L);
        // Object (16) + 4 refs (32) + scalars (~48)
        return 96L + arrayBytes;
    }
}
