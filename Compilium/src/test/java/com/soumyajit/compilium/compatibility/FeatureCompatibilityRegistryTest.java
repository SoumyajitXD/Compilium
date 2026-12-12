package com.soumyajit.compilium.compatibility;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

final class FeatureCompatibilityRegistryTest {
    private static final Set<String> EXPECTED_ALL_21 = Set.of(
            "skip_empty_particle_buckets",
            "particle_provider_cache",
            "entity_culling_no_alloc",
            "block_entity_distance_no_alloc",
            "font_width_cache",
            "string_splitter_width_no_alloc",
            "string_splitter_extended_no_alloc",
            "entity_name_tag_no_alloc",
            "cosmetic_particle_limit",
            "entity_distance_manual",
            "block_entity_distance_manual",
            "diagnostic_prediction_throttle",
            "particle_budget",
            "entity_distance",
            "entity_shadows",
            "cloud_distance",
            "section_distance",
            "block_entity_distance",
            "texture_animations",
            "ambient_ticks",
            "diagnostics_overlay"
    );

    @Test
    void all21ProductionFeaturesAreRegisteredWithMetadata() {
        List<FeatureCompatibilityRegistry.FeatureDefinition> all = FeatureCompatibilityRegistry.allFeatures();
        assertEquals(21, all.size());
        Set<String> ids = all.stream().map(FeatureCompatibilityRegistry.FeatureDefinition::id).collect(Collectors.toSet());
        assertEquals(EXPECTED_ALL_21, ids);

        assertTrue(FeatureCompatibilityRegistry.get("entity_culling_no_alloc").restartRequired());
        assertFalse(FeatureCompatibilityRegistry.get("font_width_cache").restartRequired());
        assertEquals(FeatureCompatibilityRegistry.QualityClassification.QUALITY_PRESERVING,
                FeatureCompatibilityRegistry.get("skip_empty_particle_buckets").qualityClassification());
        assertEquals(FeatureCompatibilityRegistry.QualityClassification.QUALITY_REDUCING,
                FeatureCompatibilityRegistry.get("cosmetic_particle_limit").qualityClassification());
        assertEquals(FeatureCompatibilityRegistry.QualityClassification.DIAGNOSTIC,
                FeatureCompatibilityRegistry.get("diagnostic_prediction_throttle").qualityClassification());
        assertEquals(FeatureCompatibilityRegistry.QualityClassification.DIAGNOSTIC,
                FeatureCompatibilityRegistry.get("diagnostics_overlay").qualityClassification());
    }

    @Test
    void versionParsingAndSupportedRangeChecksWorkForAllTargetMods() {
        assertTrue(ModCompatibility.isEmbeddiumVersionSupported("0.3.31"));
        assertTrue(ModCompatibility.isEmbeddiumVersionSupported("0.3.35+mc1.20.1"));
        assertFalse(ModCompatibility.isEmbeddiumVersionSupported("0.3.30"));
        assertFalse(ModCompatibility.isEmbeddiumVersionSupported("0.4.0"));
        assertFalse(ModCompatibility.isEmbeddiumVersionSupported("invalid"));

        assertTrue(ModCompatibility.isModVersionSupported("oculus", "1.8.0"));
        assertFalse(ModCompatibility.isModVersionSupported("oculus", "1.7.0"));
        assertTrue(ModCompatibility.isModVersionSupported("ferritecore", "6.0.1"));
        assertTrue(ModCompatibility.isModVersionSupported("immediatelyfast", "1.5.5"));
        assertTrue(ModCompatibility.isModVersionSupported("modernfix", "5.28.9"));
        assertTrue(ModCompatibility.isModVersionSupported("sodiumextras", "1.0.7"));
        assertTrue(ModCompatibility.isModVersionSupported("sodiumextras", "1.0.6"));
        assertFalse(ModCompatibility.isModVersionSupported("sodiumextras", "1.0.5"));
        assertTrue(ModCompatibility.isModVersionSupported("chloride", "2.0.1"));
    }

    @Test
    void environmentEvaluationDetectsMissingApisUnsupportedVersionsAndShaderTransitions() {
        Map<String, ModCompatibility.ModCheckResult> checks = Map.of(
                "embeddium", ModCompatibility.checkModVersion("embeddium", true, "0.2.10", ModCompatibility.EMBEDDIUM_RANGE),
                "oculus", ModCompatibility.checkModVersion("oculus", true, "1.8.0", ModCompatibility.OCULUS_RANGE)
        );
        ModCompatibility.EnvironmentSnapshot env = ModCompatibility.evaluateEnvironment(
                true, true, true, true, true, true, true, true, false,
                ModCompatibility.OculusState.SHADERS_DISABLED,
                ModCompatibility.OculusState.SHADERS_ENABLED,
                false,
                false,
                checks
        );
        assertTrue(env.hasMissingApis());
        assertTrue(env.missingApis().contains("embeddium:ModifyCloudRenderingEvent"));
        assertTrue(env.missingApis().contains("embeddium:RenderSectionDistanceFilterEvent"));
        assertTrue(env.hasUnsupportedVersions());
        assertTrue(env.unsupportedVersions().get(0).startsWith("embeddium:0.2.10"));
        assertTrue(env.shaderStateChanged());
        assertEquals(ModCompatibility.OculusState.SHADERS_DISABLED, env.previousOculusState());
        assertEquals(ModCompatibility.OculusState.SHADERS_ENABLED, env.oculusState());
    }

    @Test
    void dependencyAbsenceUnsupportedVersionAndEntityCullingConflictDisableFeatures() {
        ModCompatibility.EnvironmentSnapshot missingEmbeddium = new ModCompatibility.EnvironmentSnapshot(
                false, false, false, false, false, ModCompatibility.OculusState.ABSENT,
                false, false, true, false,
                List.of("embeddium"), List.of(), false, ModCompatibility.OculusState.ABSENT
        );

        FeatureCompatibilityRegistry.FeatureStatus cloudStatus = FeatureCompatibilityRegistry.evaluate(
                "cloud_distance", true, false, false, true, true,
                ModCompatibility.OculusState.ABSENT, missingEmbeddium);
        assertFalse(cloudStatus.adaptiveEligible());
        assertTrue(cloudStatus.disableReason().contains("embeddium"));

        FeatureCompatibilityRegistry.FeatureStatus cullingStatus = FeatureCompatibilityRegistry.evaluate(
                "entity_culling_no_alloc", true, true, false, true, true,
                ModCompatibility.OculusState.ABSENT, missingEmbeddium);
        assertFalse(cullingStatus.effective());
        assertTrue(cullingStatus.restartRequired());
        assertTrue(cullingStatus.disableReason().contains("EntityCulling"));

        ModCompatibility.EnvironmentSnapshot unsupportedEmbeddium = new ModCompatibility.EnvironmentSnapshot(
                true, false, false, false, false, ModCompatibility.OculusState.ABSENT,
                false, false, false, false,
                List.of(), List.of("embeddium:0.3.20 (expected [0.3.31,0.4))"), false, ModCompatibility.OculusState.ABSENT
        );
        FeatureCompatibilityRegistry.FeatureStatus sectionStatus = FeatureCompatibilityRegistry.evaluate(
                "section_distance", true, false, false, true, true,
                ModCompatibility.OculusState.ABSENT, unsupportedEmbeddium);
        assertFalse(sectionStatus.adaptiveEligible());
        assertTrue(sectionStatus.disableReason().contains("unsupported dependency version"));
    }

    @Test
    void shaderStatesAndQualityPreservingModeGateFeaturesCorrectly() {
        FeatureCompatibilityRegistry.FeatureStatus unknownShader = FeatureCompatibilityRegistry.evaluate(
                "texture_animations", true, false, false, true, true, ModCompatibility.OculusState.UNKNOWN);
        assertFalse(unknownShader.adaptiveEligible());
        assertEquals("shader state incompatible or unknown", unknownShader.disableReason());

        FeatureCompatibilityRegistry.FeatureStatus manualBeWithShaders = FeatureCompatibilityRegistry.evaluate(
                "block_entity_distance_manual", true, true, false, true, true, ModCompatibility.OculusState.SHADERS_ENABLED);
        assertFalse(manualBeWithShaders.effective());
        assertTrue(manualBeWithShaders.shaderRestricted());

        FeatureCompatibilityRegistry.FeatureStatus diagnosticInConservative = FeatureCompatibilityRegistry.evaluate(
                "diagnostic_prediction_throttle", true, false, false, false, true, ModCompatibility.OculusState.SHADERS_ENABLED);
        assertTrue(diagnosticInConservative.adaptiveEligible());

        FeatureCompatibilityRegistry.FeatureStatus qualityReducingInConservative = FeatureCompatibilityRegistry.evaluate(
                "particle_budget", true, false, false, false, true, ModCompatibility.OculusState.ABSENT);
        assertFalse(qualityReducingInConservative.adaptiveEligible());
        assertEquals("quality-preserving mode", qualityReducingInConservative.disableReason());
    }
}
