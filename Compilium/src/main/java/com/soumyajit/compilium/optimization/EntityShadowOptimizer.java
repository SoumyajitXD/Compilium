package com.soumyajit.compilium.optimization;

/**
 * Adaptive state for temporarily suppressing entity shadows during render-time pressure
 * without mutating {@code options.txt}.
 */
public final class EntityShadowOptimizer {
    private static volatile boolean temporarilyDisabled = false;

    private EntityShadowOptimizer() { }

    public static void setTemporarilyDisabled(boolean value) {
        temporarilyDisabled = value;
    }

    public static boolean isTemporarilyDisabled() {
        return temporarilyDisabled;
    }

    public static void reset() {
        temporarilyDisabled = false;
    }
}
