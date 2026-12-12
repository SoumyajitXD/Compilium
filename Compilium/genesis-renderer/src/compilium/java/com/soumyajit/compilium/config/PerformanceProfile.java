package com.soumyajit.compilium.config;

/**
 * Behavioral profiles controlling target FPS, controller responsiveness,
 * exploration, quality budget, tail-latency emphasis, and motion tolerance.
 * Selecting a profile never silently authorizes experimental features or quality reductions.
 */
public enum PerformanceProfile {
    CONSERVATIVE(45, 4, 0.0, 0.0, 0.25, 0.05, 45),
    BALANCED(60, 3, 0.25, 0.45, 0.40, 0.35, 30),
    PERFORMANCE(90, 2, 0.45, 0.85, 0.65, 0.55, 20),
    AGGRESSIVE(120, 2, 0.65, 1.25, 0.80, 0.65, 15),
    CUSTOM(0, 3, 0.25, 0.60, 0.40, 0.35, 30);

    private final int targetFps;
    private final int requiredWindows;
    private final double explorationWeight;
    private final double maxQualityBudget;
    private final double tailLatencyWeight;
    private final double maxMotionIntensity;
    private final int cooldownSeconds;

    PerformanceProfile(
            int targetFps,
            int requiredWindows,
            double explorationWeight,
            double maxQualityBudget,
            double tailLatencyWeight,
            double maxMotionIntensity,
            int cooldownSeconds
    ) {
        this.targetFps = targetFps;
        this.requiredWindows = requiredWindows;
        this.explorationWeight = explorationWeight;
        this.maxQualityBudget = maxQualityBudget;
        this.tailLatencyWeight = tailLatencyWeight;
        this.maxMotionIntensity = maxMotionIntensity;
        this.cooldownSeconds = cooldownSeconds;
    }

    public int targetFps() { return targetFps; }
    public int requiredWindows() { return requiredWindows; }
    public double explorationWeight() { return explorationWeight; }
    public double maxQualityBudget() { return maxQualityBudget; }
    public double tailLatencyWeight() { return tailLatencyWeight; }
    public double maxMotionIntensity() { return maxMotionIntensity; }
    public int cooldownSeconds() { return cooldownSeconds; }
    public boolean allowsAdaptiveQualityReductions() { return this != CONSERVATIVE; }

    public static PerformanceProfile forTarget(int fps) {
        for (PerformanceProfile profile : values()) {
            if (profile != CUSTOM && profile.targetFps == fps) return profile;
        }
        return CUSTOM;
    }

    public static PerformanceProfile fromNameOrTarget(String name, int fps) {
        if (name != null) {
            for (PerformanceProfile p : values()) {
                if (p.name().equalsIgnoreCase(name)) return p;
            }
        }
        return forTarget(fps);
    }

    public PerformanceProfile nextPreset() {
        return switch (this) {
            case CONSERVATIVE -> BALANCED;
            case BALANCED -> PERFORMANCE;
            case PERFORMANCE -> AGGRESSIVE;
            case AGGRESSIVE, CUSTOM -> CONSERVATIVE;
        };
    }
}
