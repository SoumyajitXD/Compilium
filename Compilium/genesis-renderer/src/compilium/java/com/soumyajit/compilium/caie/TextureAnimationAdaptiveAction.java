package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Reversible adaptive controller for animated texture tick-rate throttling.
 * Reduces per-frame atlas upload overhead under GPU/upload pressure while remaining cleanly reversible.
 */
public final class TextureAnimationAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean compatible();
        boolean animationPressure();
        int currentInterval();
        int maximumInterval();
        void applyTickInterval(int interval);
        void clearTickInterval();
    }

    public enum Level {
        HALF_RATE("texture_animation_half_rate", 2, 0.15),
        QUARTER_RATE("texture_animation_quarter_rate", 4, 0.30);

        private final String id;
        private final int interval;
        private final double qualityCost;

        Level(String id, int interval, double qualityCost) {
            this.id = id;
            this.interval = interval;
            this.qualityCost = qualityCost;
        }

        public String id() { return id; }
        public int interval() { return interval; }
        public double qualityCost() { return qualityCost; }
    }

    private final Runtime runtime;
    private final Level level;
    private boolean active;
    private int appliedInterval;

    public TextureAnimationAdaptiveAction(Runtime runtime, Level level) {
        this.runtime = Objects.requireNonNull(runtime);
        this.level = Objects.requireNonNull(level);
    }

    @Override
    public String id() { return level.id(); }

    public Level level() { return level; }

    @Override
    public String conflictGroup() { return "texture_animations"; }

    @Override
    public double qualityCost() { return level.qualityCost(); }

    @Override
    public double switchingCost() { return 0.02; }

    @Override
    public int levelRank() { return level.ordinal() + 1; }

    @Override
    public boolean permitted() {
        if (!runtime.authorized() || !runtime.compatible()) {
            return false;
        }
        if (active) {
            return runtime.currentInterval() == appliedInterval;
        }
        return runtime.animationPressure()
                && level.interval() <= runtime.maximumInterval()
                && level.interval() > runtime.currentInterval();
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        int target = Math.min(runtime.maximumInterval(), level.interval());
        if (target <= runtime.currentInterval()) {
            return false;
        }
        appliedInterval = target;
        active = true;
        runtime.applyTickInterval(target);
        return true;
    }

    @Override
    public void rollback() {
        if (active && runtime.currentInterval() == appliedInterval) {
            runtime.clearTickInterval();
        }
        active = false;
        appliedInterval = 0;
    }
}
