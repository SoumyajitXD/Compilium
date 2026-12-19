package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.PerformanceProfile;

/**
 * Multi-objective reward model for CAIE 3.0 action evaluation.
 * Combines mean frame-time reduction, tail-latency (P95/P99) improvement,
 * stutter-rate reduction, visual quality penalty, and switching cost.
 */
public final class QualityRewardModel {
    private static final double DEFAULT_SWITCH_WEIGHT = 1.0;
    private static final double MAX_ABS_REWARD = 10_000.0;

    private QualityRewardModel() { }

    /**
     * Convenience evaluation when only mean frame times and quality/switching costs are available.
     */
    public static double evaluate(
            double beforeMean,
            double afterMean,
            double qualityCost,
            double switchingCost,
            double tailWeight,
            double qualityWeight
    ) {
        return evaluate(
                beforeMean, afterMean,
                beforeMean, afterMean,
                beforeMean, afterMean,
                0.0, 0.0,
                qualityCost, switchingCost,
                tailWeight, qualityWeight, DEFAULT_SWITCH_WEIGHT
        );
    }

    /**
     * Full multi-objective evaluation using weights derived from {@link PerformanceProfile}.
     */
    public static double evaluate(
            double beforeMean,
            double afterMean,
            double beforeP95,
            double afterP95,
            double beforeP99,
            double afterP99,
            double beforeStutter,
            double afterStutter,
            double qualityCost,
            double switchingCost,
            PerformanceProfile profile
    ) {
        double tailWeight = profile != null ? profile.tailLatencyWeight() : 0.40;
        double qualityWeight = qualityWeightFor(profile);
        return evaluate(
                beforeMean, afterMean,
                beforeP95, afterP95,
                beforeP99, afterP99,
                beforeStutter, afterStutter,
                qualityCost, switchingCost,
                tailWeight, qualityWeight, DEFAULT_SWITCH_WEIGHT
        );
    }

    /**
     * Full multi-objective evaluation with explicit weights.
     * Returns {@code 0.0} if core mean frame-time inputs are non-finite.
     */
    public static double evaluate(
            double beforeMean,
            double afterMean,
            double beforeP95,
            double afterP95,
            double beforeP99,
            double afterP99,
            double beforeStutter,
            double afterStutter,
            double qualityCost,
            double switchingCost,
            double tailWeight,
            double qualityWeight,
            double switchWeight
    ) {
        if (!Double.isFinite(beforeMean) || !Double.isFinite(afterMean)) {
            return 0.0;
        }
        double meanDeltaMs = beforeMean - afterMean;
        double safeBeforeP95 = finiteOr(beforeP95, beforeMean);
        double safeAfterP95 = finiteOr(afterP95, afterMean);
        double safeBeforeP99 = finiteOr(beforeP99, safeBeforeP95);
        double safeAfterP99 = finiteOr(afterP99, safeAfterP95);
        double tailDeltaMs = (safeBeforeP95 - safeAfterP95) + 0.5 * (safeBeforeP99 - safeAfterP99);

        double safeBeforeStutter = finiteOr(beforeStutter, 0.0);
        double safeAfterStutter = finiteOr(afterStutter, 0.0);
        double stutterDelta = safeBeforeStutter - safeAfterStutter;

        double safeQualityCost = Math.max(0.0, finiteOr(qualityCost, 0.0));
        double safeSwitchingCost = Math.max(0.0, finiteOr(switchingCost, 0.0));
        double safeTailWeight = Math.max(0.0, finiteOr(tailWeight, 0.0));
        double safeQualityWeight = Math.max(0.0, finiteOr(qualityWeight, 1.0));
        double safeSwitchWeight = Math.max(0.0, finiteOr(switchWeight, DEFAULT_SWITCH_WEIGHT));

        double reward = meanDeltaMs
                + safeTailWeight * tailDeltaMs
                + 10.0 * stutterDelta
                - safeQualityWeight * safeQualityCost
                - safeSwitchWeight * safeSwitchingCost;
        if (!Double.isFinite(reward)) {
            return 0.0;
        }
        return Math.max(-MAX_ABS_REWARD, Math.min(MAX_ABS_REWARD, reward));
    }

    /**
     * Confidence-weighted multi-objective evaluation: scales performance-gain terms by
     * {@code confidence} in {@code [0, 1]} while keeping quality and switching costs unscaled,
     * preventing noisy comparisons from falsely rewarding expensive quality reductions.
     */
    public static double evaluateWithConfidence(
            double beforeMean,
            double afterMean,
            double beforeP95,
            double afterP95,
            double beforeP99,
            double afterP99,
            double beforeStutter,
            double afterStutter,
            double qualityCost,
            double switchingCost,
            double tailWeight,
            double qualityWeight,
            double switchWeight,
            double confidence
    ) {
        if (!Double.isFinite(beforeMean) || !Double.isFinite(afterMean)) {
            return 0.0;
        }
        double c = Double.isFinite(confidence) ? Math.max(0.0, Math.min(1.0, confidence)) : 0.0;
        double meanDeltaMs = beforeMean - afterMean;
        double safeBeforeP95 = finiteOr(beforeP95, beforeMean);
        double safeAfterP95 = finiteOr(afterP95, afterMean);
        double safeBeforeP99 = finiteOr(beforeP99, safeBeforeP95);
        double safeAfterP99 = finiteOr(afterP99, safeAfterP95);
        double tailDeltaMs = (safeBeforeP95 - safeAfterP95) + 0.5 * (safeBeforeP99 - safeAfterP99);

        double safeBeforeStutter = finiteOr(beforeStutter, 0.0);
        double safeAfterStutter = finiteOr(afterStutter, 0.0);
        double stutterDelta = safeBeforeStutter - safeAfterStutter;

        double safeQualityCost = Math.max(0.0, finiteOr(qualityCost, 0.0));
        double safeSwitchingCost = Math.max(0.0, finiteOr(switchingCost, 0.0));
        double safeTailWeight = Math.max(0.0, finiteOr(tailWeight, 0.0));
        double safeQualityWeight = Math.max(0.0, finiteOr(qualityWeight, 1.0));
        double safeSwitchWeight = Math.max(0.0, finiteOr(switchWeight, DEFAULT_SWITCH_WEIGHT));

        double perfGain = meanDeltaMs + safeTailWeight * tailDeltaMs + 10.0 * stutterDelta;
        // Scale positive gains by confidence; keep regressions unattenuated for safety.
        double weightedPerf = perfGain > 0.0 ? perfGain * c : perfGain;
        double reward = weightedPerf
                - safeQualityWeight * safeQualityCost
                - safeSwitchWeight * safeSwitchingCost;
        if (!Double.isFinite(reward)) {
            return 0.0;
        }
        return Math.max(-MAX_ABS_REWARD, Math.min(MAX_ABS_REWARD, reward));
    }

    /**
     * Computes a diminishing-returns multiplier for multi-action stacking.
     * Returns {@code 1.0} when {@code activeCount <= 1} and decays smoothly as more actions stack.
     */
    public static double computeDiminishingFactor(int activeCount) {
        return 1.0 / (1.0 + 0.20 * Math.max(0, activeCount - 1));
    }

    public static double qualityWeightFor(PerformanceProfile profile) {
        if (profile == null) {
            return 1.25;
        }
        return switch (profile) {
            case CONSERVATIVE -> 2.00;
            case BALANCED, CUSTOM -> 1.25;
            case PERFORMANCE -> 0.90;
            case AGGRESSIVE -> 0.65;
        };
    }

    private static double finiteOr(double value, double fallback) {
        return Double.isFinite(value) ? value : fallback;
    }
}
