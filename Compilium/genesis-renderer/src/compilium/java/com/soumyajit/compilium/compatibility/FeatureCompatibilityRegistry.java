package com.soumyajit.compilium.compatibility;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Single source of truth for compatibility metadata, dependency requirements,
 * shader restrictions, quality classifications, and runtime eligibility across
 * all 21 production features in Compilium.
 */
public final class FeatureCompatibilityRegistry {
    public enum QualityClassification {
        QUALITY_PRESERVING,
        QUALITY_REDUCING,
        DIAGNOSTIC
    }

    public enum FeatureCategory {
        OPTIMIZATION,
        RENDERING_CONTROL,
        ADAPTIVE_ACTION,
        DIAGNOSTIC
    }

    public record DependencyRequirement(
            String modId,
            String versionRange,
            boolean required,
            String note
    ) { }

    public record CompatibilityRestriction(
            String modId,
            String reason,
            boolean hardDisable
    ) { }

    public record FeatureDefinition(
            String id,
            FeatureCategory category,
            QualityClassification qualityClassification,
            List<DependencyRequirement> dependencies,
            List<CompatibilityRestriction> compatibilityRestrictions,
            boolean shaderRestricted,
            boolean restartRequired,
            boolean adaptiveAction
    ) {
        public boolean qualityReducing() {
            return qualityClassification == QualityClassification.QUALITY_REDUCING;
        }
    }

    public record FeatureStatus(
            String id,
            boolean configured,
            boolean effective,
            List<DependencyRequirement> dependencies,
            List<CompatibilityRestriction> compatibilityRestrictions,
            boolean shaderRestricted,
            QualityClassification qualityClassification,
            boolean adaptiveEligible,
            String disableReason,
            boolean restartRequired
    ) { }

    private static final DependencyRequirement EMBEDDIUM_REQ = new DependencyRequirement(
            "embeddium", ModCompatibility.EMBEDDIUM_RANGE, true, "Embeddium public render APIs");
    private static final DependencyRequirement OCULUS_OPT = new DependencyRequirement(
            "oculus", ModCompatibility.OCULUS_RANGE, false, "Optional shader state detection via IrisApi");
    private static final DependencyRequirement IMMEDIATELYFAST_COEXIST = new DependencyRequirement(
            "immediatelyfast", ModCompatibility.IMMEDIATELYFAST_RANGE, false, "Coexists with ImmediatelyFast font/HUD batching");
    private static final DependencyRequirement MODERNFIX_COEXIST = new DependencyRequirement(
            "modernfix", ModCompatibility.MODERNFIX_RANGE, false, "Coexists with ModernFix");
    private static final DependencyRequirement FERRITECORE_COEXIST = new DependencyRequirement(
            "ferritecore", ModCompatibility.FERRITECORE_RANGE, false, "Coexists with FerriteCore");
    private static final DependencyRequirement SODIUM_EXTRAS_COEXIST = new DependencyRequirement(
            "sodiumextras", ModCompatibility.SODIUM_EXTRAS_RANGE, false, "Coexists with Sodium Extras");
    private static final DependencyRequirement CHLORIDE_COEXIST = new DependencyRequirement(
            "chloride", ModCompatibility.CHLORIDE_RANGE, false, "Coexists with Chloride");

    private static final CompatibilityRestriction ENTITY_CULLING_RESTRICTION = new CompatibilityRestriction(
            "entityculling",
            "Disabled automatically when EntityCulling is installed to avoid redundant frustum culling mixin",
            true
    );

    private static final Map<String, FeatureDefinition> REGISTRY;
    private static final List<FeatureDefinition> ALL_FEATURES;

    static {
        Map<String, FeatureDefinition> map = new LinkedHashMap<>();

        // 8 Quality-Preserving Optimizations
        register(map, new FeatureDefinition(
                "skip_empty_particle_buckets",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(FERRITECORE_COEXIST, MODERNFIX_COEXIST),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "particle_provider_cache",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(MODERNFIX_COEXIST),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "entity_culling_no_alloc",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(MODERNFIX_COEXIST),
                List.of(ENTITY_CULLING_RESTRICTION),
                false,
                true,
                false
        ));
        register(map, new FeatureDefinition(
                "block_entity_distance_no_alloc",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "font_width_cache",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(IMMEDIATELYFAST_COEXIST),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "string_splitter_width_no_alloc",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(IMMEDIATELYFAST_COEXIST),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "string_splitter_extended_no_alloc",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(IMMEDIATELYFAST_COEXIST),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "entity_name_tag_no_alloc",
                FeatureCategory.OPTIMIZATION,
                QualityClassification.QUALITY_PRESERVING,
                List.of(IMMEDIATELYFAST_COEXIST),
                List.of(),
                false,
                false,
                false
        ));

        // 3 Manual Rendering Controls
        register(map, new FeatureDefinition(
                "cosmetic_particle_limit",
                FeatureCategory.RENDERING_CONTROL,
                QualityClassification.QUALITY_REDUCING,
                List.of(SODIUM_EXTRAS_COEXIST),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "entity_distance_manual",
                FeatureCategory.RENDERING_CONTROL,
                QualityClassification.QUALITY_REDUCING,
                List.of(CHLORIDE_COEXIST),
                List.of(),
                false,
                false,
                false
        ));
        register(map, new FeatureDefinition(
                "block_entity_distance_manual",
                FeatureCategory.RENDERING_CONTROL,
                QualityClassification.QUALITY_REDUCING,
                List.of(OCULUS_OPT, CHLORIDE_COEXIST),
                List.of(),
                true,
                false,
                false
        ));

        // 9 Adaptive Actions
        register(map, new FeatureDefinition(
                "diagnostic_prediction_throttle",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.DIAGNOSTIC,
                List.of(),
                List.of(),
                false,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "particle_budget",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(SODIUM_EXTRAS_COEXIST),
                List.of(),
                false,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "entity_distance",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(CHLORIDE_COEXIST),
                List.of(),
                false,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "entity_shadows",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(OCULUS_OPT),
                List.of(),
                true,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "cloud_distance",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(EMBEDDIUM_REQ, OCULUS_OPT, SODIUM_EXTRAS_COEXIST),
                List.of(),
                true,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "section_distance",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(EMBEDDIUM_REQ, OCULUS_OPT),
                List.of(),
                true,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "block_entity_distance",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(OCULUS_OPT, CHLORIDE_COEXIST),
                List.of(),
                true,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "texture_animations",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(OCULUS_OPT, IMMEDIATELYFAST_COEXIST),
                List.of(),
                true,
                false,
                true
        ));
        register(map, new FeatureDefinition(
                "ambient_ticks",
                FeatureCategory.ADAPTIVE_ACTION,
                QualityClassification.QUALITY_REDUCING,
                List.of(),
                List.of(),
                false,
                false,
                true
        ));

        // 1 Diagnostics Feature
        register(map, new FeatureDefinition(
                "diagnostics_overlay",
                FeatureCategory.DIAGNOSTIC,
                QualityClassification.DIAGNOSTIC,
                List.of(),
                List.of(),
                false,
                false,
                false
        ));

        REGISTRY = Collections.unmodifiableMap(map);
        ALL_FEATURES = List.copyOf(map.values());
    }

    private FeatureCompatibilityRegistry() { }

    private static void register(Map<String, FeatureDefinition> map, FeatureDefinition def) {
        if (map.put(def.id(), def) != null) {
            throw new IllegalStateException("Duplicate feature id: " + def.id());
        }
    }

    public static List<FeatureDefinition> allFeatures() {
        return ALL_FEATURES;
    }

    public static FeatureDefinition get(String id) {
        return id == null ? null : REGISTRY.get(id);
    }

    public static boolean contains(String id) {
        return id != null && REGISTRY.containsKey(id);
    }

    public static boolean shaderPermits(String id, ModCompatibility.OculusState state) {
        FeatureDefinition def = get(id);
        if (def == null || state == null) return false;
        return !def.shaderRestricted()
                || state == ModCompatibility.OculusState.ABSENT
                || state == ModCompatibility.OculusState.SHADERS_DISABLED;
    }

    public static boolean eligible(
            String id,
            boolean configured,
            boolean protectedSetting,
            boolean qualityReductionsAllowed,
            boolean runtimePrerequisites,
            ModCompatibility.OculusState shaderState
    ) {
        FeatureDefinition def = get(id);
        if (def == null || !def.adaptiveAction() || !configured || protectedSetting || !runtimePrerequisites) {
            return false;
        }
        if (def.qualityReducing() && !qualityReductionsAllowed) {
            return false;
        }
        return shaderPermits(id, shaderState);
    }

    public static FeatureStatus evaluate(
            String id,
            boolean configured,
            boolean active,
            boolean protectedSetting,
            boolean qualityReductionsAllowed,
            boolean runtimePrerequisites,
            ModCompatibility.OculusState shaderState
    ) {
        return evaluate(id, configured, active, protectedSetting, qualityReductionsAllowed,
                runtimePrerequisites, shaderState, null);
    }

    public static FeatureStatus evaluate(
            String id,
            boolean configured,
            boolean active,
            boolean protectedSetting,
            boolean qualityReductionsAllowed,
            boolean runtimePrerequisites,
            ModCompatibility.OculusState shaderState,
            ModCompatibility.EnvironmentSnapshot env
    ) {
        FeatureDefinition def = get(id);
        if (def == null) {
            throw new IllegalArgumentException("Unknown feature id: " + id);
        }

        ModCompatibility.OculusState effectiveShaderState = shaderState != null
                ? shaderState
                : (env != null ? env.oculusState() : null);

        List<CompatibilityRestriction> activeRestrictions = new ArrayList<>();
        String hardRestrictionReason = null;
        if (env != null) {
            for (CompatibilityRestriction restriction : def.compatibilityRestrictions()) {
                if ("entityculling".equals(restriction.modId()) && env.entityCullingLoaded()) {
                    activeRestrictions.add(restriction);
                    if (restriction.hardDisable()) {
                        hardRestrictionReason = restriction.reason();
                    }
                }
            }
        }

        String missingDepReason = null;
        if (env != null) {
            for (DependencyRequirement dep : def.dependencies()) {
                if (dep.required() && "embeddium".equals(dep.modId()) && !env.embeddiumLoaded()) {
                    missingDepReason = "required dependency missing: embeddium";
                    break;
                }
            }
            if (missingDepReason == null && env.hasUnsupportedVersions()) {
                for (DependencyRequirement dep : def.dependencies()) {
                    if (dep.required()) {
                        for (String u : env.unsupportedVersions()) {
                            if (u.startsWith(dep.modId() + ":")) {
                                missingDepReason = "unsupported dependency version: " + u;
                                break;
                            }
                        }
                    }
                }
            }
        }

        boolean shaderOk = shaderPermits(id, effectiveShaderState);
        boolean qualityOk = !def.qualityReducing() || qualityReductionsAllowed;

        String reason;
        if (hardRestrictionReason != null) {
            reason = hardRestrictionReason;
        } else if (missingDepReason != null) {
            reason = missingDepReason;
        } else if (!shaderOk) {
            reason = "shader state incompatible or unknown";
        } else if (!runtimePrerequisites) {
            reason = "runtime prerequisite unavailable";
        } else if (protectedSetting) {
            reason = "protected by user";
        } else if (!configured) {
            reason = "not enabled by user";
        } else if (def.adaptiveAction() && !qualityOk) {
            reason = "quality-preserving mode";
        } else {
            reason = "permitted";
        }

        boolean adaptiveEligible = def.adaptiveAction()
                && hardRestrictionReason == null
                && missingDepReason == null
                && eligible(id, configured, protectedSetting, qualityReductionsAllowed, runtimePrerequisites, effectiveShaderState);

        boolean effective = active && hardRestrictionReason == null && missingDepReason == null;
        if (def.shaderRestricted() && !shaderOk && !def.adaptiveAction()) {
            effective = false;
        }

        return new FeatureStatus(
                def.id(),
                configured,
                effective,
                def.dependencies(),
                activeRestrictions.isEmpty() ? def.compatibilityRestrictions() : List.copyOf(activeRestrictions),
                def.shaderRestricted(),
                def.qualityClassification(),
                adaptiveEligible,
                reason,
                def.restartRequired()
        );
    }
}
