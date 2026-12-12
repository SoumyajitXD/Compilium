package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Reversible adaptive controller for cosmetic client ambient tick frequency scaling.
 * Reduces non-gameplay ambient tick work under CPU/render pressure.
 */
public final class AmbientTickAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean compatible();
        boolean pressure();
        double currentScale();
        double minimumScale();
        void applyAmbientScale(double scale);
        void clearAmbientScale();
    }

    public enum Level {
        REDUCED("ambient_ticks_reduced", 0.65, 0.15),
        MINIMAL("ambient_ticks_minimal", 0.35, 0.35);

        private final String id;
        private final double scale;
        private final double qualityCost;

        Level(String id, double scale, double qualityCost) {
            this.id = id;
            this.scale = scale;
            this.qualityCost = qualityCost;
        }

        public String id() { return id; }
        public double scale() { return scale; }
        public double qualityCost() { return qualityCost; }
    }

    private static final double EPSILON = 1e-4;
    private final Runtime runtime;
    private final Level level;
    private boolean active;
    private double appliedScale = Double.NaN;

    public AmbientTickAdaptiveAction(Runtime runtime, Level level) {
        this.runtime = Objects.requireNonNull(runtime);
        this.level = Objects.requireNonNull(level);
    }

    @Override
    public String id() { return level.id(); }

    public Level level() { return level; }

    @Override
    public String conflictGroup() { return "ambient_ticks"; }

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
            return Math.abs(runtime.currentScale() - appliedScale) <= EPSILON;
        }
        double current = runtime.currentScale();
        return runtime.pressure()
                && Double.isFinite(current)
                && level.scale() >= runtime.minimumScale() - EPSILON
                && level.scale() < current - 0.02;
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        double target = Math.max(runtime.minimumScale(), level.scale());
        if (target >= runtime.currentScale() - 0.02) {
            return false;
        }
        appliedScale = target;
        runtime.applyAmbientScale(target);
        active = true;
        return true;
    }

    @Override
    public void rollback() {
        if (active && Math.abs(runtime.currentScale() - appliedScale) <= EPSILON) {
            runtime.clearAmbientScale();
        }
        active = false;
        appliedScale = Double.NaN;
    }
}
