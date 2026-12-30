package com.soumyajit.compilium.ml;

import java.util.Arrays;

/**
 * Deterministic rule-based baseline workload classifier.
 * Serves both as a zero-warmup fallback and as an honest benchmark baseline
 * against {@link OnlineWorkloadClassifier}.
 */
public final class HeuristicWorkloadClassifier implements WorkloadClassifier {
    private double lastConfidence;

    @Override
    public WorkloadCategory classify(
            FeatureVector features,
            double[] normalizedFeatures,
            double targetBudgetMs,
            double[] probsOut
    ) {
        if (probsOut != null && probsOut.length >= WorkloadCategory.COUNT) {
            Arrays.fill(probsOut, 0, WorkloadCategory.COUNT, 0.0);
        }

        if (features == null || !features.isFinite() || !(targetBudgetMs > 0.0)) {
            lastConfidence = 0.0;
            setProb(probsOut, WorkloadCategory.UNKNOWN, 1.0);
            return WorkloadCategory.UNKNOWN;
        }

        double frameMs = features.get(FeatureVector.IDX_FRAME_TIME_MS);
        double chunk = features.get(FeatureVector.IDX_CHUNK_ACTIVITY);
        double entity = features.get(FeatureVector.IDX_ENTITY_PRESSURE);
        double particle = features.get(FeatureVector.IDX_PARTICLE_PRESSURE);
        double heap = features.get(FeatureVector.IDX_HEAP_PRESSURE);
        double gcMs = features.get(FeatureVector.IDX_GC_PAUSE_MS);
        double shader = features.get(FeatureVector.IDX_SHADER_ACTIVE);
        double serverRatio = features.get(FeatureVector.IDX_SERVER_TICK_RATIO);
        double deltaMs = features.get(FeatureVector.IDX_FRAME_DELTA_MS);

        WorkloadCategory result;
        double conf;

        if (serverRatio >= 0.85) {
            result = WorkloadCategory.SERVER_TICK_BOUND;
            conf = clamp(0.65 + (serverRatio - 0.85) * 0.8, 0.65, 0.95);
        } else if (heap >= 0.85 || gcMs >= 12.0) {
            result = WorkloadCategory.MEMORY_PRESSURE;
            double heapTerm = Math.max(0.0, heap - 0.80) * 1.5;
            double gcTerm = Math.max(0.0, gcMs - 10.0) * 0.02;
            conf = clamp(0.65 + Math.max(heapTerm, gcTerm), 0.65, 0.95);
        } else if (chunk >= 0.65 && deltaMs >= targetBudgetMs * 0.45) {
            result = WorkloadCategory.TRANSIENT_LOADING;
            conf = clamp(0.60 + (chunk - 0.65) * 0.5, 0.60, 0.92);
        } else if (chunk >= 0.50 && frameMs >= targetBudgetMs * 0.90) {
            result = WorkloadCategory.CHUNK_BOUND;
            conf = clamp(0.60 + (chunk - 0.50) * 0.5, 0.60, 0.90);
        } else if (entity >= 0.55 && frameMs >= targetBudgetMs * 0.85) {
            result = WorkloadCategory.ENTITY_HEAVY;
            double pressureBoost = entity >= 0.85 ? 0.10 : 0.0;
            conf = clamp(0.60 + (entity - 0.55) * 0.5 + pressureBoost, 0.60, 0.95);
        } else if (frameMs >= targetBudgetMs * 0.95 || (shader >= 0.5 && particle >= 0.65 && frameMs >= targetBudgetMs * 0.85)) {
            result = WorkloadCategory.RENDER_BOUND;
            double ratio = frameMs / targetBudgetMs;
            conf = clamp(0.55 + (ratio - 0.90) * 0.4, 0.55, 0.90);
        } else {
            result = WorkloadCategory.STABLE;
            double headroom = 1.0 - (frameMs / targetBudgetMs);
            conf = clamp(0.60 + Math.max(0.0, headroom) * 0.6, 0.60, 0.92);
        }

        lastConfidence = conf;
        if (probsOut != null && probsOut.length >= WorkloadCategory.COUNT) {
            double residual = (1.0 - conf) / (WorkloadCategory.COUNT - 1);
            Arrays.fill(probsOut, 0, WorkloadCategory.COUNT, residual);
            probsOut[result.ordinal()] = conf;
        }
        return result;
    }

    private static void setProb(double[] probsOut, WorkloadCategory cat, double value) {
        if (probsOut != null && probsOut.length >= WorkloadCategory.COUNT) {
            probsOut[cat.ordinal()] = value;
        }
    }

    private static double clamp(double v, double lo, double hi) {
        if (v < lo) {
            return lo;
        }
        return Math.min(v, hi);
    }

    @Override
    public double getLastConfidence() {
        return lastConfidence;
    }

    @Override
    public void reset() {
        lastConfidence = 0.0;
    }

    @Override
    public long estimatedMemoryBytes() {
        return 32L;
    }
}
