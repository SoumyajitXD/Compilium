package com.soumyajit.compilium.optimization;

import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Adaptive budget scaler for ClientLevel.animateTick's random block ambient particle loop (vanilla 667 iterations).
 * Scale 1.0 preserves full vanilla density; lower scales (clamped to [0.25, 1.0]) reduce iterations under load.
 * Tracks ambient tick attempts independently of CosmeticParticleSettings and remains allowlist-only for
 * purely cosmetic vanilla ambient effects.
 */
public final class AmbientTickBudget {
    private static final Set<String> ALLOWLISTED_AMBIENT_EFFECTS = Set.of(
            "minecraft:ash",
            "minecraft:white_ash",
            "minecraft:crimson_spore",
            "minecraft:warped_spore",
            "minecraft:spore_blossom_air",
            "minecraft:cherry_leaves"
    );

    private static final AtomicLong ATTEMPTS = new AtomicLong();
    private static volatile double scale = 1.0D;
    private static volatile boolean manualDisabled = false;

    private AmbientTickBudget() { }

    public static void setManualDisabled(boolean value) {
        manualDisabled = value;
    }

    public static boolean isManualDisabled() {
        return manualDisabled;
    }

    /** Sets the ambient tick iteration scale factor, clamped to [0.25, 1.0]. */
    public static void setScale(double value) {
        if (Double.isNaN(value)) {
            scale = 1.0D;
            return;
        }
        scale = Math.max(0.25D, Math.min(1.0D, value));
    }

    public static double getScale() {
        return scale;
    }

    /** Resets the ambient tick scale back to 1.0 (full vanilla budget). */
    public static void reset() {
        scale = 1.0D;
    }

    /** Returns the scaled iteration count, guaranteed to be at least 1 unless manually disabled. */
    public static int effectiveIterations(int original) {
        if (manualDisabled) {
            return 0;
        }
        if (original > 0) {
            ATTEMPTS.incrementAndGet();
        }
        double currentScale = scale;
        if (currentScale >= 1.0D) {
            return original;
        }
        return (int) Math.max(1L, Math.round(original * currentScale));
    }

    /** Total ambient tick loop invocations observed independently of CosmeticParticleSettings. */
    public static long attempts() {
        return ATTEMPTS.get();
    }

    /** Resets the observed ambient tick attempt counter. */
    public static void resetAttempts() {
        ATTEMPTS.set(0L);
    }

    /** Returns true only for purely cosmetic vanilla ambient effects on the explicit allowlist. */
    public static boolean isAllowlistedEffect(String effectId) {
        if (effectId == null || effectId.isEmpty()) {
            return false;
        }
        String normalized = effectId.indexOf(':') >= 0 ? effectId : "minecraft:" + effectId;
        return ALLOWLISTED_AMBIENT_EFFECTS.contains(normalized);
    }
}
