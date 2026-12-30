package com.soumyajit.compilium.compatibility;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ModCompatibilityPolicyTest {
    @Test
    void explicitPoliciesCoverAllEmbeddedDeferredAndIncompatibleMods() {
        assertEquals(ModCompatibility.CompatibilityPolicy.EMBEDDED_COMPATIBILITY_PROVIDER,
                ModCompatibility.policyFor("embeddium"));
        assertEquals(ModCompatibility.CompatibilityPolicy.EMBEDDED_COMPATIBILITY_PROVIDER,
                ModCompatibility.policyFor("rubidium"));

        assertEquals(ModCompatibility.CompatibilityPolicy.DEFER_TO_STANDALONE,
                ModCompatibility.policyFor("ferritecore"));
        assertEquals(ModCompatibility.CompatibilityPolicy.DEFER_TO_STANDALONE,
                ModCompatibility.policyFor("modernfix"));
        assertEquals(ModCompatibility.CompatibilityPolicy.DEFER_TO_STANDALONE,
                ModCompatibility.policyFor("immediatelyfast"));

        assertEquals(ModCompatibility.CompatibilityPolicy.SUPPORTED_OPTIONAL_CLIENT,
                ModCompatibility.policyFor("oculus"));
        assertEquals(ModCompatibility.CompatibilityPolicy.SUPPORTED_OPTIONAL_CLIENT,
                ModCompatibility.policyFor("iris"));

        for (String incompatible : new String[]{
                "sodium", "sodiumextras", "embeddium_extra", "rubidium_extra",
                "chloride", "textrues_embeddium_options"
        }) {
            assertEquals(ModCompatibility.CompatibilityPolicy.INCOMPATIBLE_STANDALONE,
                    ModCompatibility.policyFor(incompatible), "Policy mismatch for " + incompatible);
            assertTrue(ModCompatibility.isIncompatibleStandaloneMod(incompatible));
        }

        assertEquals(ModCompatibility.CompatibilityPolicy.UNKNOWN, ModCompatibility.policyFor(null));
        assertEquals(ModCompatibility.CompatibilityPolicy.UNKNOWN, ModCompatibility.policyFor("some_other_mod"));
        assertFalse(ModCompatibility.isIncompatibleStandaloneMod("ferritecore"));
        assertEquals(13, ModCompatibility.allPolicies().size());
    }
}
