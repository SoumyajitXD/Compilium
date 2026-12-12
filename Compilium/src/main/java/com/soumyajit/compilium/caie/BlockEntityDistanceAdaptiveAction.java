package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Reversible adaptive controller for block-entity render distance scaling.
 * Temporarily trims far block-entity rendering without altering world data or user preferences.
 */
public final class BlockEntityDistanceAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean compatible();
        boolean blockEntityPressure();
        double currentScale();
        double minimumScale();
        void applyDistanceScale(double scale);
        void clearDistanceScale();
    }

    public enum Level {
        SLIGHT("block_entity_distance_slight", 0.85, 0.20),
        MODERATE("block_entity_distance_moderate", 0.70, 0.40),
        MINIMAL("block_entity_distance_minimal", 0.55, 0.65);

        private final String id;
        private final double factor;
        private final double qualityCost;

        Level(String id, double factor, double qualityCost) {
            this.id = id;
            this.factor = factor;
            this.qualityCost = qualityCost;
        }

        public String id() { return id; }
        public double factor() { return factor; }
        public double qualityCost() { return qualityCost; }
    }

    private static final double EPSILON = 1e-4;
    private final Runtime runtime;
    private final Level level;
    private boolean active;
    private double appliedScale = Double.NaN;

    public BlockEntityDistanceAdaptiveAction(Runtime runtime, Level level) {
        this.runtime = Objects.requireNonNull(runtime);
        this.level = Objects.requireNonNull(level);
    }

    @Override
    public String id() { return level.id(); }

    public Level level() { return level; }

    @Override
    public String conflictGroup() { return "block_entity_distance"; }

    @Override
    public double qualityCost() { return level.qualityCost(); }

    @Override
    public double switchingCost() { return 0.04; }

    @Override
    public int levelRank() { return level.ordinal() + 1; }

    @Override
    public boolean permitted() {
        if (!runtime.authorized() || !runtime.compatible()) {
            return false;
        }
        if (active) {
            return Math.abs(runtime.currentScale() - appliedScale) <= EPSILON;
        }
        double current = runtime.currentScale();
        double min = runtime.minimumScale();
        return runtime.blockEntityPressure() && Double.isFinite(current) && current > min + 0.05;
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        double current = runtime.currentScale();
        double min = runtime.minimumScale();
        double target = Math.max(min, Math.min(current, current * level.factor()));
        target = Math.round(target * 20.0) / 20.0;
        if (target >= current - 0.02) {
            return false;
        }
        appliedScale = target;
        active = true;
        runtime.applyDistanceScale(target);
        return true;
    }

    @Override
    public void rollback() {
        if (active && Math.abs(runtime.currentScale() - appliedScale) <= EPSILON) {
            runtime.clearDistanceScale();
        }
        active = false;
        appliedScale = Double.NaN;
    }
}
