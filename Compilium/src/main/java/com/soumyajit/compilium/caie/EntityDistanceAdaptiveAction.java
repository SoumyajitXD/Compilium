package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Reversible adaptive controller for entity render distance scaling.
 * Temporarily applies a multiplier in [0.25, 1.0] via {@code EntityDistanceOptimizer} without mutating
 * {@code Options.entityDistanceScaling()} or persisting to {@code options.txt}, and detects external
 * user modifications to {@code userBaseScale()} so it yields cleanly.
 */
public final class EntityDistanceAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean compatible();
        boolean entityPressure();
        double userBaseScale();
        double temporaryScale();
        double minimumScale();
        void setTemporaryScale(double scale);
    }

    public enum Level {
        SLIGHT("entity_distance_slight", 0.85, 0.25),
        MODERATE("entity_distance_moderate", 0.70, 0.45),
        STRONG("entity_distance_strong", 0.55, 0.70);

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
    private double capturedUserBaseScale = Double.NaN;
    private double appliedScale = Double.NaN;

    public EntityDistanceAdaptiveAction(Runtime runtime, Level level) {
        this.runtime = Objects.requireNonNull(runtime);
        this.level = Objects.requireNonNull(level);
    }

    @Override
    public String id() { return level.id(); }

    public Level level() { return level; }

    @Override
    public String conflictGroup() { return "entity_distance"; }

    @Override
    public double qualityCost() { return level.qualityCost(); }

    @Override
    public double switchingCost() { return 0.05; }

    @Override
    public int levelRank() { return level.ordinal() + 1; }

    @Override
    public boolean permitted() {
        if (!runtime.authorized() || !runtime.compatible()) {
            return false;
        }
        if (active) {
            // Detect external user modification to Options.entityDistanceScaling() or external reset of temporaryScale().
            return Double.isFinite(capturedUserBaseScale)
                    && Math.abs(runtime.userBaseScale() - capturedUserBaseScale) <= EPSILON
                    && Math.abs(runtime.temporaryScale() - appliedScale) <= EPSILON;
        }
        double userBase = runtime.userBaseScale();
        double currentTemp = runtime.temporaryScale();
        double min = runtime.minimumScale();
        return runtime.entityPressure()
                && Double.isFinite(userBase) && userBase > 0.0
                && Double.isFinite(currentTemp)
                && currentTemp > min + 0.05;
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        double currentTemp = runtime.temporaryScale();
        double min = runtime.minimumScale();
        double target = Math.max(min, Math.min(currentTemp, currentTemp * level.factor()));
        target = Math.round(target * 20.0) / 20.0;
        if (target >= currentTemp - 0.02) {
            return false;
        }
        capturedUserBaseScale = runtime.userBaseScale();
        appliedScale = target;
        active = true;
        runtime.setTemporaryScale(target);
        return true;
    }

    @Override
    public void rollback() {
        if (active && Math.abs(runtime.temporaryScale() - appliedScale) <= EPSILON) {
            runtime.setTemporaryScale(1.0);
        }
        active = false;
        capturedUserBaseScale = Double.NaN;
        appliedScale = Double.NaN;
    }
}
