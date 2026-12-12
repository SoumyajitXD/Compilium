package com.soumyajit.compilium.optimization;

/**
 * Adaptive state for temporarily suppressing entity shadows during render-time pressure
 * without mutating {@code options.txt}.
 */
public final class EntityShadowOptimizer {
    private static volatile boolean temporarilyDisabled = false;
    private static volatile boolean manualDisabled = false;

    private EntityShadowOptimizer() { }

    public static void setTemporarilyDisabled(boolean value) {
        temporarilyDisabled = value;
    }

    public static boolean isTemporarilyDisabled() {
        return temporarilyDisabled;
    }

    public static void setManualDisabled(boolean value) {
        manualDisabled = value;
    }

    public static boolean isManualDisabled() {
        return manualDisabled;
    }

    public static boolean isShadowsSuppressed() {
        return manualDisabled || temporarilyDisabled;
    }

    public static void reset() {
        temporarilyDisabled = false;
    }
}
