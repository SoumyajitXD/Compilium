package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Reversible adaptive controller for Embeddium's RenderSectionDistanceFilterEvent.
 * Smoothly trims the farthest rendered chunk sections without triggering chunk rebuilds
 * or modifying simulation distance.
 */
public final class SectionDistanceAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean apiAvailable();
        boolean compatible();
        int currentRenderDistance();
        float minimumScale();
        void applySectionScale(float scale);
        void clearSectionScale();
    }

    public enum Level {
        SLIGHT("section_distance_slight", 0.90F, 0.30),
        MODERATE("section_distance_moderate", 0.80F, 0.55),
        COMPACT("section_distance_compact", 0.70F, 0.80);

        private final String id;
        private final float scale;
        private final double qualityCost;

        Level(String id, float scale, double qualityCost) {
            this.id = id;
            this.scale = scale;
            this.qualityCost = qualityCost;
        }

        public String id() { return id; }
        public float scale() { return scale; }
        public double qualityCost() { return qualityCost; }
    }

    private final Runtime runtime;
    private final Level level;
    private boolean active;

    public SectionDistanceAdaptiveAction(Runtime runtime, Level level) {
        this.runtime = Objects.requireNonNull(runtime);
        this.level = Objects.requireNonNull(level);
    }

    @Override
    public String id() { return level.id(); }

    public Level level() { return level; }

    @Override
    public String conflictGroup() { return "section_distance"; }

    @Override
    public double qualityCost() { return level.qualityCost(); }

    @Override
    public double switchingCost() { return 0.06; }

    @Override
    public int levelRank() { return level.ordinal() + 1; }

    @Override
    public boolean permitted() {
        return runtime.authorized()
                && runtime.apiAvailable()
                && runtime.compatible()
                && runtime.currentRenderDistance() >= 6
                && level.scale() >= runtime.minimumScale() - 1e-4F;
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        float target = Math.max(runtime.minimumScale(), level.scale());
        active = true;
        runtime.applySectionScale(target);
        return true;
    }

    @Override
    public void rollback() {
        if (active) runtime.clearSectionScale();
        active = false;
    }
}
