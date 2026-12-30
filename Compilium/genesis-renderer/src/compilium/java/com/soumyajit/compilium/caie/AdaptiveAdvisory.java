package com.soumyajit.compilium.caie;

/**
 * Pure-Java immutable advisory value passed from external predictors (e.g., CAML)
 * into CAIE without introducing a compile-time dependency cycle.
 *
 * <p>Advisories occupy the lowest tier ({@link PolicyPrecedence#ML_RECOMMENDATION})
 * and can never override safety, compatibility, side restriction, user configuration,
 * restart-required rules, or CAIE cooldown/suspension guards.
 */
public record AdaptiveAdvisory(
        double predictedFrameMs,
        double pressureRatio,
        double confidence,
        String workloadCategoryName,
        boolean warmupComplete,
        boolean outlier,
        boolean valid
) {
    /** Sentinel representing an absent advisory. */
    public static final AdaptiveAdvisory NONE =
            new AdaptiveAdvisory(Double.NaN, Double.NaN, 0.0, "unknown", false, false, false);

    /** Default minimum prediction confidence required for CAIE to accept an advisory. */
    public static final double DEFAULT_MIN_CONFIDENCE = 0.60;

    private static final double MAX_PLAUSIBLE_FRAME_MS = 10_000.0;
    private static final double MAX_PLAUSIBLE_PRESSURE_RATIO = 100.0;

    public AdaptiveAdvisory {
        workloadCategoryName = (workloadCategoryName == null || workloadCategoryName.isBlank())
                ? "unknown"
                : workloadCategoryName.trim();
    }

    /**
     * Returns true only when the advisory is marked valid, warmup is complete,
     * the sample is not an outlier, numeric fields are finite/bounded, and
     * {@code confidence} meets {@code minConfidence}.
     */
    public boolean isUsable(double minConfidence) {
        return rejectionReason(minConfidence).isEmpty();
    }

    /**
     * Returns an empty string when usable, or a concise human-readable rejection reason otherwise.
     */
    public String rejectionReason(double minConfidence) {
        if (!valid) {
            return "invalid advisory";
        }
        if (!warmupComplete) {
            return "ML warmup incomplete";
        }
        if (outlier) {
            return "outlier frame";
        }
        if (!Double.isFinite(predictedFrameMs) || predictedFrameMs <= 0.0 || predictedFrameMs > MAX_PLAUSIBLE_FRAME_MS) {
            return "invalid predicted frame time";
        }
        if (!Double.isFinite(pressureRatio) || pressureRatio <= 0.0 || pressureRatio > MAX_PLAUSIBLE_PRESSURE_RATIO) {
            return "invalid pressure ratio";
        }
        if (!Double.isFinite(confidence) || confidence < 0.0 || confidence > 1.0) {
            return "invalid confidence";
        }
        double threshold = clampMinConfidence(minConfidence);
        if (confidence < threshold) {
            return "low confidence";
        }
        return "";
    }

    private static double clampMinConfidence(double minConfidence) {
        if (!Double.isFinite(minConfidence)) {
            return DEFAULT_MIN_CONFIDENCE;
        }
        return Math.max(0.0, Math.min(1.0, minConfidence));
    }
}
