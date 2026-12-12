package com.soumyajit.compilium.compatibility;

import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ModCompatibilityTest {
    @Test void renderTickSnapshotSelectionCoversEveryShaderTransitionAndManualCap() {
        for (var previous : ModCompatibility.OculusState.values()) {
            for (var current : ModCompatibility.OculusState.values()) {
                assertEquals(previous != current, ModCompatibility.needsRenderTickSnapshot(previous, current, 0));
                assertTrue(ModCompatibility.needsRenderTickSnapshot(previous, current, 64));
            }
        }
        assertTrue(ModCompatibility.needsRenderTickSnapshot(ModCompatibility.OculusState.ABSENT, null, 0));
    }
    @Test void manualDistanceControlsPreventConfoundedAdaptiveTrials() {
        assertTrue(AdaptiveFeatureRegistry.manualEntityDistanceAllowsAdaptation(1.0));
        assertFalse(AdaptiveFeatureRegistry.manualEntityDistanceAllowsAdaptation(0.5));
        assertFalse(AdaptiveFeatureRegistry.manualEntityDistanceAllowsAdaptation(Double.NaN));
        assertTrue(AdaptiveFeatureRegistry.manualBlockEntityDistanceAllowsAdaptation(0));
        assertFalse(AdaptiveFeatureRegistry.manualBlockEntityDistanceAllowsAdaptation(64));
    }
    @Test
    void adaptiveRegistryFailsClosedAndDistinguishesUserProtection() {
        var feature = AdaptiveFeatureRegistry.Feature.CLOUD_DISTANCE;
        for (var state : ModCompatibility.OculusState.values()) {
            boolean expected = state == ModCompatibility.OculusState.ABSENT
                    || state == ModCompatibility.OculusState.SHADERS_DISABLED;
            assertEquals(expected, AdaptiveFeatureRegistry.shaderPermits(feature, state));
        }
        assertFalse(AdaptiveFeatureRegistry.shaderPermits(feature, null));
        var protectedStatus = AdaptiveFeatureRegistry.evaluate(feature, true, true, true, true, true,
                ModCompatibility.OculusState.ABSENT);
        assertFalse(protectedStatus.adaptiveEligible());
        assertTrue(protectedStatus.effective()); // caller can observe an active action awaiting revocation
        assertEquals("protected by user", protectedStatus.reason());
        assertFalse(AdaptiveFeatureRegistry.evaluate(feature, true, false, false, true, false,
                ModCompatibility.OculusState.ABSENT).adaptiveEligible());
        assertFalse(AdaptiveFeatureRegistry.evaluate(feature, true, false, false, false, true,
                ModCompatibility.OculusState.ABSENT).adaptiveEligible());
        assertTrue(AdaptiveFeatureRegistry.evaluate(feature, true, true, false, true, true,
                ModCompatibility.OculusState.SHADERS_DISABLED).effective());
        assertTrue(AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.PARTICLE_BUDGET,
                ModCompatibility.OculusState.UNKNOWN));
    }
    @Test
    void oculusGatesAreActionSpecific() {
        assertTrue(ModCompatibility.canAdjustParticleBudget(ModCompatibility.OculusState.SHADERS_ENABLED));
        assertTrue(ModCompatibility.canAdjustEntityDistance(ModCompatibility.OculusState.SHADERS_ENABLED));

        assertFalse(ModCompatibility.canAdjustCloudDistance(ModCompatibility.OculusState.SHADERS_ENABLED));
        assertFalse(ModCompatibility.canAdjustTextureAnimations(ModCompatibility.OculusState.SHADERS_ENABLED));
        assertFalse(ModCompatibility.canAdjustTextureAnimations(ModCompatibility.OculusState.UNKNOWN));
        assertTrue(ModCompatibility.activeRestrictionSummary(ModCompatibility.OculusState.UNKNOWN).contains("texture_animations"));
        assertFalse(ModCompatibility.canAdjustEntityShadows(ModCompatibility.OculusState.SHADERS_ENABLED));
        assertFalse(ModCompatibility.canAdjustSectionDistance(ModCompatibility.OculusState.SHADERS_ENABLED));

        assertTrue(ModCompatibility.canAdjustCloudDistance(ModCompatibility.OculusState.SHADERS_DISABLED));
        assertTrue(ModCompatibility.canAdjustEntityShadows(ModCompatibility.OculusState.SHADERS_DISABLED));
        assertTrue(ModCompatibility.canAdjustSectionDistance(ModCompatibility.OculusState.SHADERS_DISABLED));

        assertEquals(ModCompatibility.OculusState.ABSENT, ModCompatibility.detectOculusState(false));
        assertEquals("none", ModCompatibility.activeRestrictionSummary(ModCompatibility.OculusState.ABSENT));
        assertTrue(ModCompatibility.activeRestrictionSummary(ModCompatibility.OculusState.SHADERS_ENABLED).contains("entity_shadows"));
        assertTrue(ModCompatibility.activeRestrictionSummary(ModCompatibility.OculusState.UNKNOWN).contains("unverified"));
        assertNotNull(ModCompatibility.embeddiumVersion());
        assertFalse(ModCompatibility.entityCullingLoaded());
        assertFalse(ModCompatibility.emfLoaded());
        assertFalse(ModCompatibility.modernFixLoaded());
        assertFalse(ModCompatibility.ferriteCoreLoaded());
        assertFalse(ModCompatibility.immediatelyFastLoaded());
    }

    @Test
    void profilesHaveDistinctBehavioralParameters() {
        assertFalse(PerformanceProfile.CONSERVATIVE.allowsAdaptiveQualityReductions());
        assertTrue(PerformanceProfile.BALANCED.allowsAdaptiveQualityReductions());
        assertTrue(PerformanceProfile.AGGRESSIVE.maxQualityBudget() > PerformanceProfile.BALANCED.maxQualityBudget());
        assertTrue(PerformanceProfile.PERFORMANCE.cooldownSeconds() < PerformanceProfile.CONSERVATIVE.cooldownSeconds());
    }
}
