package com.soumyajit.compilium.caie;

import java.util.Locale;

/**
 * Compact immutable diagnostic snapshot exposing CAIE operating state,
 * detected workload category, prediction confidence, current decision/veto,
 * suspended-action count, and closed-loop outcome status.
 *
 * <p>Intended for Advanced HUD display and diagnostics only (never allocated per frame).
 */
public record CaieDiagnosticState(
        String operatingState,
        String workloadCategory,
        double predictionConfidence,
        String currentDecision,
        String vetoReason,
        int suspendedActionCount,
        String outcomeStatus,
        boolean advisoryPresent
) {
    public static final CaieDiagnosticState EMPTY = new CaieDiagnosticState(
            "OBSERVING",
            "unknown",
            Double.NaN,
            "HOLD",
            "",
            0,
            "PENDING",
            false
    );

    public CaieDiagnosticState {
        operatingState = sanitize(operatingState, "OBSERVING");
        workloadCategory = sanitize(workloadCategory, "unknown");
        currentDecision = sanitize(currentDecision, "HOLD");
        vetoReason = vetoReason == null ? "" : vetoReason.trim();
        suspendedActionCount = Math.max(0, suspendedActionCount);
        outcomeStatus = sanitize(outcomeStatus, "PENDING");
    }

    /**
     * Returns true only when there is meaningful advisory, veto, or suspension detail worth displaying.
     */
    public boolean hasDiagnosticDetail() {
        return advisoryPresent || !vetoReason.isEmpty() || suspendedActionCount > 0;
    }

    /**
     * Formats a single concise line suitable for the Advanced Performance HUD.
     */
    public String formatCompactHudLine() {
        StringBuilder sb = new StringBuilder(64);
        sb.append("CAIE[").append(operatingState).append("] ");
        sb.append(workloadCategory);
        if (Double.isFinite(predictionConfidence) && predictionConfidence >= 0.0) {
            int pct = (int) Math.round(Math.min(1.0, predictionConfidence) * 100.0);
            sb.append(" | conf ").append(pct).append('%');
        }
        sb.append(" | ").append(currentDecision);
        if (!vetoReason.isEmpty()) {
            sb.append(" (veto: ").append(vetoReason).append(')');
        }
        if (suspendedActionCount > 0) {
            sb.append(" | susp ").append(suspendedActionCount);
        }
        if (!"PENDING".equals(outcomeStatus)) {
            sb.append(" | ").append(outcomeStatus.toUpperCase(Locale.ROOT));
        }
        return sb.toString();
    }

    private static String sanitize(String raw, String fallback) {
        return (raw == null || raw.isBlank()) ? fallback : raw.trim();
    }
}
