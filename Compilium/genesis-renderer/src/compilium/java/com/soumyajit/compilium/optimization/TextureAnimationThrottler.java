package com.soumyajit.compilium.optimization;

/**
 * Adaptive throttler for TextureAtlas.cycleAnimationFrames() under sustained frame-time pressure.
 * Interval 1 runs every tick (normal); higher intervals (up to 8) skip intermediate animation ticks.
 */
public final class TextureAnimationThrottler {
    private static volatile int interval = 1;
    private static volatile boolean manualDisabled = false;

    private TextureAnimationThrottler() { }

    /** Sets the animation cycle interval, clamped to [1, 8]. */
    public static void setInterval(int value) {
        interval = Math.max(1, Math.min(8, value));
    }

    public static int getInterval() {
        return interval;
    }

    public static void setManualDisabled(boolean value) {
        manualDisabled = value;
    }

    public static boolean isManualDisabled() {
        return manualDisabled;
    }

    /** Resets the throttler back to unthrottled (interval = 1) state. */
    public static void reset() {
        interval = 1;
    }

    /** Returns true if the current animation tick for the given atlas tick counter should run. */
    public static boolean shouldRunTick(int atlasTick) {
        if (manualDisabled) {
            return false;
        }
        int currentInterval = interval;
        if (currentInterval <= 1) {
            return true;
        }
        return Math.floorMod(atlasTick, currentInterval) == 0;
    }
}
