package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Explicit 7-tier policy precedence hierarchy for Compilium CAIE decisions.
 * Lower rank values strictly override higher rank values:
 * <ol>
 *   <li>{@link #SAFETY_CORRECTNESS}</li>
 *   <li>{@link #COMPATIBILITY}</li>
 *   <li>{@link #SIDE_RESTRICTION}</li>
 *   <li>{@link #USER_CONFIG}</li>
 *   <li>{@link #RESTART_REQUIRED}</li>
 *   <li>{@link #CAIE_DECISION}</li>
 *   <li>{@link #ML_RECOMMENDATION}</li>
 * </ol>
 *
 * Pure Java, thread-safe, and allocation-free on veto checks.
 */
public enum PolicyPrecedence {
    SAFETY_CORRECTNESS(1, "safety/correctness"),
    COMPATIBILITY(2, "compatibility"),
    SIDE_RESTRICTION(3, "side restriction"),
    USER_CONFIG(4, "user config"),
    RESTART_REQUIRED(5, "restart required"),
    CAIE_DECISION(6, "CAIE decision"),
    ML_RECOMMENDATION(7, "ML recommendation");

    private final int rank;
    private final String label;

    PolicyPrecedence(int rank, String label) {
        this.rank = rank;
        this.label = label;
    }

    /** Numeric priority where 1 is highest authority and 7 is lowest. */
    public int rank() {
        return rank;
    }

    /** Short human-readable label for diagnostics and HUD output. */
    public String label() {
        return label;
    }

    /** Returns true if this tier has strictly higher authority than {@code other}. */
    public boolean overrides(PolicyPrecedence other) {
        return other != null && this.rank < other.rank;
    }

    /**
     * Result of evaluating a proposed action or advisory against the 7-tier hierarchy.
     */
    public record PolicyDecision(PolicyPrecedence winner, boolean allowed, String vetoReason) {
        public PolicyDecision {
            Objects.requireNonNull(winner, "winner must not be null");
            vetoReason = vetoReason == null ? "" : vetoReason.trim();
        }

        public boolean isVetoed() {
            return !allowed;
        }

        public static PolicyDecision allow(PolicyPrecedence winner) {
            return new PolicyDecision(winner, true, "");
        }

        public static PolicyDecision allow(PolicyPrecedence winner, String reason) {
            return new PolicyDecision(winner, true, reason);
        }

        public static PolicyDecision veto(PolicyPrecedence winner, String reason) {
            String sanitized = (reason == null || reason.isBlank()) ? winner.label() + " veto" : reason.trim();
            return new PolicyDecision(winner, false, sanitized);
        }
    }

    /**
     * Structured inputs across all 7 precedence tiers for evaluating a proposed runtime action.
     */
    public record PolicyRequest(
            boolean safetyAllowed,
            String safetyVetoReason,
            boolean compatibilityAllowed,
            String compatibilityVetoReason,
            boolean sideAllowed,
            String sideVetoReason,
            boolean userConfigAllowed,
            String userConfigVetoReason,
            boolean runtimeAdjustable,
            String restartVetoReason,
            boolean caieAllowed,
            String caieVetoReason,
            boolean mlRecommended,
            String mlReason
    ) {
        public static PolicyRequest allowAll() {
            return new PolicyRequest(
                    true, "",
                    true, "",
                    true, "",
                    true, "",
                    true, "",
                    true, "",
                    true, ""
            );
        }
    }

    /**
     * Evaluates a {@link PolicyRequest} strictly from tier 1 to tier 7.
     * The first disallowing tier wins and vetoes all lower tiers.
     */
    public static PolicyDecision evaluate(PolicyRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return evaluate(
                request.safetyAllowed(), request.safetyVetoReason(),
                request.compatibilityAllowed(), request.compatibilityVetoReason(),
                request.sideAllowed(), request.sideVetoReason(),
                request.userConfigAllowed(), request.userConfigVetoReason(),
                request.runtimeAdjustable(), request.restartVetoReason(),
                request.caieAllowed(), request.caieVetoReason(),
                request.mlRecommended(), request.mlReason()
        );
    }

    /**
     * Primitive-argument evaluator enforcing strict tier order 1 through 7.
     * Returns immediately on the highest-priority vetoing tier.
     */
    public static PolicyDecision evaluate(
            boolean safetyAllowed, String safetyVetoReason,
            boolean compatibilityAllowed, String compatibilityVetoReason,
            boolean sideAllowed, String sideVetoReason,
            boolean userConfigAllowed, String userConfigVetoReason,
            boolean runtimeAdjustable, String restartVetoReason,
            boolean caieAllowed, String caieVetoReason,
            boolean mlRecommended, String mlReason
    ) {
        if (!safetyAllowed) {
            return PolicyDecision.veto(SAFETY_CORRECTNESS, safetyVetoReason);
        }
        if (!compatibilityAllowed) {
            return PolicyDecision.veto(COMPATIBILITY, compatibilityVetoReason);
        }
        if (!sideAllowed) {
            return PolicyDecision.veto(SIDE_RESTRICTION, sideVetoReason);
        }
        if (!userConfigAllowed) {
            return PolicyDecision.veto(USER_CONFIG, userConfigVetoReason);
        }
        if (!runtimeAdjustable) {
            return PolicyDecision.veto(RESTART_REQUIRED, restartVetoReason);
        }
        if (!caieAllowed) {
            return PolicyDecision.veto(CAIE_DECISION, caieVetoReason);
        }
        if (!mlRecommended) {
            return PolicyDecision.veto(ML_RECOMMENDATION,
                    (mlReason == null || mlReason.isBlank()) ? "no ML recommendation" : mlReason);
        }
        return PolicyDecision.allow(CAIE_DECISION, mlReason);
    }

    /**
     * Checks an advisory input at the lowest authority tier ({@link #ML_RECOMMENDATION}).
     * Rejects null, invalid, warmup-incomplete, outlier, or low-confidence advisories.
     */
    public static PolicyDecision evaluateAdvisory(AdaptiveAdvisory advisory, double minConfidence) {
        if (advisory == null) {
            return PolicyDecision.veto(ML_RECOMMENDATION, "advisory absent");
        }
        String rejection = advisory.rejectionReason(minConfidence);
        if (!rejection.isEmpty()) {
            return PolicyDecision.veto(ML_RECOMMENDATION, rejection);
        }
        return PolicyDecision.allow(ML_RECOMMENDATION);
    }
}
