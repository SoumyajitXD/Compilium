package com.soumyajit.compilium.compatibility;

/**
 * Static metadata and eligibility for adaptive action families, delegating to
 * {@link FeatureCompatibilityRegistry} as the single source of truth.
 */
public final class AdaptiveFeatureRegistry {
    public enum Feature {
        PARTICLE_BUDGET("particle_budget", false, false),
        ENTITY_DISTANCE("entity_distance", false, false),
        ENTITY_SHADOWS("entity_shadows", true, false),
        CLOUD_DISTANCE("cloud_distance", true, true),
        SECTION_DISTANCE("section_distance", true, true),
        BLOCK_ENTITY_DISTANCE("block_entity_distance", true, false),
        TEXTURE_ANIMATIONS("texture_animations", true, false),
        AMBIENT_TICKS("ambient_ticks", false, false);

        private final String id;
        private final boolean shaderRestricted;
        private final boolean requiresEmbeddiumApi;

        Feature(String id, boolean shaderRestricted, boolean requiresEmbeddiumApi) {
            this.id = id;
            this.shaderRestricted = shaderRestricted;
            this.requiresEmbeddiumApi = requiresEmbeddiumApi;
        }

        public String id() { return id; }
        public boolean shaderRestricted() { return shaderRestricted; }
        public boolean requiresEmbeddiumApi() { return requiresEmbeddiumApi; }
        public boolean qualityReducing() {
            FeatureCompatibilityRegistry.FeatureDefinition def = FeatureCompatibilityRegistry.get(id);
            return def == null || def.qualityReducing();
        }
    }

    public record Status(boolean configured, boolean effective, boolean adaptiveEligible, String reason) { }

    private AdaptiveFeatureRegistry() { }

    /** Do not run a distance trial whose effect is masked by a manual cap. */
    public static boolean manualEntityDistanceAllowsAdaptation(double manualScale) {
        return Double.isFinite(manualScale) && manualScale >= 1.0;
    }

    public static boolean manualBlockEntityDistanceAllowsAdaptation(int manualCap) {
        return manualCap == 0;
    }

    public static boolean shaderPermits(Feature feature, ModCompatibility.OculusState state) {
        if (feature == null || state == null) return false;
        return FeatureCompatibilityRegistry.shaderPermits(feature.id(), state);
    }

    /** Allocation-free form for runtime checks. */
    public static boolean eligible(Feature feature, boolean configured, boolean protectedSetting,
                                   boolean qualityReductionsAllowed, boolean runtimePrerequisites,
                                   ModCompatibility.OculusState shaderState) {
        if (feature == null) return false;
        return FeatureCompatibilityRegistry.eligible(
                feature.id(), configured, protectedSetting, qualityReductionsAllowed, runtimePrerequisites, shaderState);
    }

    /** The caller supplies actual detected API capability and user permissions; no optional class is resolved here. */
    public static Status evaluate(Feature feature, boolean configured, boolean active, boolean protectedSetting,
                                  boolean qualityReductionsAllowed, boolean runtimePrerequisites,
                                  ModCompatibility.OculusState shaderState) {
        if (feature == null) throw new IllegalArgumentException("feature required");
        FeatureCompatibilityRegistry.FeatureStatus status = FeatureCompatibilityRegistry.evaluate(
                feature.id(), configured, active, protectedSetting, qualityReductionsAllowed,
                runtimePrerequisites, shaderState);
        return new Status(status.configured(), status.effective(), status.adaptiveEligible(), status.disableReason());
    }
}
