package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Reversible adaptive controller for Embeddium's cloud render-distance API (ModifyCloudRenderingEvent).
 * Automatically disabled when clouds are off or when Oculus shaders own cloud rendering.
 */
public final class CloudDistanceAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean apiAvailable();
        boolean compatible();
        boolean cloudsVisible();
        int minimumCloudChunks();
        default int currentEffectiveRenderDistance() { return 32; }
        void applyCloudDistance(int chunks);
        void clearCloudDistance();
    }

    public enum Level {
        REDUCED("cloud_distance_reduced", 8, 0.15),
        COMPACT("cloud_distance_compact", 4, 0.30),
        MINIMAL("cloud_distance_minimal", 2, 0.45);

        private final String id;
        private final int chunks;
        private final double qualityCost;

        Level(String id, int chunks, double qualityCost) {
            this.id = id;
            this.chunks = chunks;
            this.qualityCost = qualityCost;
        }

        public String id() { return id; }
        public int chunks() { return chunks; }
        public double qualityCost() { return qualityCost; }
    }

    private final Runtime runtime;
    private final Level level;
    private boolean active;

    public CloudDistanceAdaptiveAction(Runtime runtime, Level level) {
        this.runtime = Objects.requireNonNull(runtime);
        this.level = Objects.requireNonNull(level);
    }

    @Override
    public String id() { return level.id(); }

    public Level level() { return level; }

    @Override
    public String conflictGroup() { return "cloud_distance"; }

    @Override
    public double qualityCost() { return level.qualityCost(); }

    @Override
    public double switchingCost() { return 0.02; }

    @Override
    public int levelRank() { return level.ordinal() + 1; }

    @Override
    public boolean permitted() {
        return runtime.authorized()
                && runtime.apiAvailable()
                && runtime.compatible()
                && runtime.cloudsVisible()
                && runtime.currentEffectiveRenderDistance() > level.chunks()
                && level.chunks() >= runtime.minimumCloudChunks();
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        int target = Math.max(runtime.minimumCloudChunks(), level.chunks());
        active = true;
        runtime.applyCloudDistance(target);
        return true;
    }

    @Override
    public void rollback() {
        if (active) runtime.clearCloudDistance();
        active = false;
    }
}
