package com.soumyajit.compilium.caie;

import java.util.List;
import java.util.Locale;

/**
 * Resolves the authoritative effective state and human-readable explanation for CAIE
 * so the HUD and diagnostics never report an unexplained "INACTIVE" or falsely claim
 * "ACTIVE" merely because a configuration checkbox is enabled.
 */
public final class CaieStatusResolver {
    public enum EffectiveState {
        DISABLED_BY_USER("INACTIVE", "disabled by user"),
        DIAGNOSTICS_DISABLED("INACTIVE", "frame diagnostics off"),
        NO_ELIGIBLE_ACTIONS("INACTIVE", "no permitted actions"),
        COMPATIBILITY_RESTRICTED("INACTIVE", "compatibility restricted"),
        WAITING_FOR_WORLD("WAITING", "waiting for world"),
        FRAME_CAP_LIMITED("PAUSED", "VSync/FPS cap active"),
        WARMING_UP("WARMING UP", "warming up"),
        OBSERVING("OBSERVING", "observing baseline"),
        TARGET_SATISFIED("TARGET MET", "target satisfied"),
        ACTIVE("ACTIVE", "active"),
        RECOVERY_COOLDOWN("COOLDOWN", "recovery cooldown"),
        QUALITY_BUDGET_EXHAUSTED("BUDGET FULL", "quality budget exhausted"),
        SAFE_FALLBACK("SAFE FALLBACK", "safety supervisor tripped"),
        INITIALIZATION_ERROR("ERROR", "initialization error");

        private final String badge;
        private final String defaultReason;

        EffectiveState(String badge, String defaultReason) {
            this.badge = badge;
            this.defaultReason = defaultReason;
        }

        public String badge() { return badge; }
        public String defaultReason() { return defaultReason; }
    }

    public record Resolution(
            EffectiveState state,
            String reason,
            String hudLine
    ) { }

    public record Context(
            boolean configReady,
            boolean adaptiveEnabled,
            boolean diagnosticsEnabled,
            boolean anyActionPermitted,
            boolean anyActionEligible,
            boolean inWorld,
            boolean frameCapLimited,
            long warmupRemainingSeconds,
            boolean safetyTripped,
            String safetyReason,
            boolean initError,
            String initErrorMessage,
            AdaptiveController.State controllerState,
            List<String> activeActions,
            double latestMeanMs,
            double targetMs,
            double qualityBudgetUsed,
            double maxQualityBudget
    ) { }

    private CaieStatusResolver() { }

    public static Resolution resolve(Context ctx) {
        if (ctx.initError()) {
            String msg = sanitize(ctx.initErrorMessage(), "storage/init failed");
            return new Resolution(EffectiveState.INITIALIZATION_ERROR, msg,
                    "CAIE: ERROR (" + msg + ")");
        }
        if (!ctx.configReady()) {
            return new Resolution(EffectiveState.INITIALIZATION_ERROR, "config not ready",
                    "CAIE: INACTIVE (config not ready)");
        }
        if (!ctx.adaptiveEnabled()) {
            return new Resolution(EffectiveState.DISABLED_BY_USER, "disabled by user",
                    "CAIE: INACTIVE (disabled by user)");
        }
        // CAIE operates autonomously without requiring development diagnostics or HUD.
        if (!ctx.anyActionPermitted()) {
            return new Resolution(EffectiveState.NO_ELIGIBLE_ACTIONS, "no permitted actions",
                    "CAIE: INACTIVE (no permitted actions)");
        }
        if (!ctx.anyActionEligible()) {
            return new Resolution(EffectiveState.COMPATIBILITY_RESTRICTED, "compatibility/profile restricted",
                    "CAIE: INACTIVE (compatibility restricted)");
        }
        if (ctx.safetyTripped()) {
            String reason = sanitize(ctx.safetyReason(), "safety tripped");
            return new Resolution(EffectiveState.SAFE_FALLBACK, reason,
                    "CAIE: SAFE FALLBACK (" + reason + ")");
        }
        if (!ctx.inWorld()) {
            return new Resolution(EffectiveState.WAITING_FOR_WORLD, "world unavailable or paused",
                    "CAIE: WAITING (world unavailable or paused)");
        }
        if (ctx.frameCapLimited()) {
            return new Resolution(EffectiveState.FRAME_CAP_LIMITED, "VSync/FPS cap active",
                    "CAIE: PAUSED (VSync/FPS cap)");
        }
        if (ctx.warmupRemainingSeconds() > 0L) {
            String reason = "warming up (" + ctx.warmupRemainingSeconds() + "s)";
            return new Resolution(EffectiveState.WARMING_UP, reason,
                    "CAIE: WARMING UP (" + ctx.warmupRemainingSeconds() + "s)");
        }

        List<String> actions = ctx.activeActions() == null ? List.of() : ctx.activeActions();
        String actionText = actions.isEmpty() ? "none" : String.join(",", actions);

        AdaptiveController.State ctrlState = ctx.controllerState();
        if (ctrlState == AdaptiveController.State.DEGRADED) {
            return new Resolution(EffectiveState.SAFE_FALLBACK, "controller degraded",
                    "CAIE: DEGRADED | " + actionText);
        }
        if (ctrlState == AdaptiveController.State.COOLDOWN) {
            return new Resolution(EffectiveState.RECOVERY_COOLDOWN, "cooldown",
                    "CAIE: COOLDOWN | " + actionText);
        }
        if (!actions.isEmpty() && (ctrlState == AdaptiveController.State.APPLIED
                || ctrlState == AdaptiveController.State.RETAINED)) {
            if (ctx.maxQualityBudget() > 0.0
                    && ctx.qualityBudgetUsed() >= ctx.maxQualityBudget() - 1e-6
                    && Double.isFinite(ctx.latestMeanMs())
                    && ctx.latestMeanMs() > ctx.targetMs()) {
                return new Resolution(EffectiveState.QUALITY_BUDGET_EXHAUSTED, "quality budget exhausted",
                        "CAIE: BUDGET FULL | " + actionText);
            }
            return new Resolution(EffectiveState.ACTIVE, "active",
                    "CAIE: ACTIVE | " + actionText);
        }
        if (Double.isFinite(ctx.latestMeanMs()) && ctx.latestMeanMs() > 0.0
                && ctx.latestMeanMs() <= ctx.targetMs()) {
            return new Resolution(EffectiveState.TARGET_SATISFIED, "target satisfied",
                    "CAIE: TARGET MET | none");
        }
        return new Resolution(EffectiveState.OBSERVING, "observing",
                String.format(Locale.ROOT, "CAIE: OBSERVING | %s", actionText));
    }

    /**
     * Resolves the authoritative status identically to {@link #resolve(Context)}, while allowing
     * callers to bundle an optional {@link CaieDiagnosticState} without altering existing badges.
     */
    public static Resolution resolveWithDiagnostics(Context ctx, CaieDiagnosticState diagnostics) {
        return resolve(ctx);
    }

    private static String sanitize(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String trimmed = raw.trim();
        return trimmed;
    }
}
