package com.soumyajit.compilium.mixin;

import org.junit.jupiter.api.Test;
import java.util.Properties;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class UpstreamFeaturePolicyTest {
    private static final String IF = "com.soumyajit.compilium.upstream.immediatelyfast.mixin.";
    private static final String FC = "com.soumyajit.compilium.ferritecore.mixin.";
    private static final String MF = "com.soumyajit.compilium.upstream.modernfix.mixin.";

    @Test void dedicatedServerOnlySelectsCommonFeatures() {
        var policy = new UpstreamFeaturePolicy(new Properties(), false, Set.of());
        assertTrue(policy.enabled(FC + "blockstatecache.FaceSturdyCacheMixin"));
        assertTrue(policy.enabled(MF + "perf.tag_id_caching.TagEntryMixin"));
        assertFalse(policy.enabled(IF + "FastFontLookupMixin"));
        assertFalse(policy.enabled(FC + "mrl.ModelResourceLocationMixin"));
        assertFalse(policy.enabled(MF + "perf.cache_profile_texture_url.SkinManagerMixin"));
    }

    @Test void standaloneModulesAlwaysTakePrecedence() {
        Properties preferences = new Properties();
        preferences.setProperty("ferritecore", "true");
        var policy = new UpstreamFeaturePolicy(preferences, true, Set.of("ferritecore", "modernfix", "immediatelyfast"));
        assertFalse(policy.enabled(FC + "blockstatecache.FaceSturdyCacheMixin"));
        assertFalse(policy.enabled(MF + "perf.tag_id_caching.TagEntryMixin"));
        assertFalse(policy.enabled(IF + "FastFontLookupMixin"));
    }

    @Test void disableGroupAtomicallyAndKeepIndependentGroups() {
        Properties preferences = new Properties();
        preferences.setProperty("modernfix.tag_id_caching", "false");
        var policy = new UpstreamFeaturePolicy(preferences, true, Set.of());
        assertFalse(policy.enabled(MF + "perf.tag_id_caching.TagEntryMixin"));
        assertFalse(policy.enabled(MF + "perf.tag_id_caching.TagOrElementLocationMixin"));
        assertTrue(policy.enabled(MF + "perf.forge_registry_lambda.RegistryObjectMixin"));
    }

    @Test void driverSensitiveUploadAndModelCompactionRemainRestricted() {
        var policy = new UpstreamFeaturePolicy(new Properties(), true, Set.of("oculus"));
        assertFalse(policy.enabled(IF + "FastBufferUploadMixin"));
        assertTrue(policy.enabled(IF + "FastFontLookupMixin"));
        assertTrue(policy.enabled(IF + "FastTextDrawerMixin"));
        assertTrue(policy.enabled(IF + "FontAtlasResizeMixin"));
        assertFalse(policy.enabled(FC + "modelsides.SimpleBakedModelMixin"));
        assertFalse(policy.enabled("foreign.mixin.ConflictingMixin"));
    }

    @Test void dev2NewFeatureGroupsRespectSideAndDependencies() {
        var serverPolicy = new UpstreamFeaturePolicy(new Properties(), false, Set.of());
        assertTrue(serverPolicy.enabled(FC + "fastmap.FastMapStateHolderMixin"));
        assertTrue(serverPolicy.enabledFeature("ferritecore.replace_property_map"));
        assertFalse(serverPolicy.enabledFeature("ferritecore.compact_fastmap"));
        assertFalse(serverPolicy.enabledFeature("ferritecore.populate_neighbor_table"));
        assertFalse(serverPolicy.enabled(FC + "predicates.AndConditionMixin"));
        assertFalse(serverPolicy.enabled(FC + "dedupbakedquad.SimpleModelBuilderMixin"));
        assertFalse(serverPolicy.enabled(FC + "dedupmultipart.MixinMultipartBuilder"));
        assertFalse(serverPolicy.enabled(IF + "FastTextDrawerMixin"));
        assertFalse(serverPolicy.enabled(IF + "FontAtlasResizeMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.fast_registry_validation.ForgeRegistryMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.fast_forge_dummies.NamespacedHolderHelperMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.remove_biome_temperature_cache.BiomeMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.deduplicate_wall_shapes.WallBlockMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.compact_bit_storage.PalettedContainerMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.cache_blockstate_cache_arrays.AbstractBlockStateCacheMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.fix_loop_spin_waiting.MinecraftServerMixin"));
        assertFalse(serverPolicy.enabled(MF + "perf.compact_entity_models.CubeDefinitionMixin"));
        assertFalse(serverPolicy.enabled(MF + "bugfix.model_data_manager_cme.ModelDataManagerMixin"));

        Properties noFastMap = new Properties();
        noFastMap.setProperty("ferritecore.fastmap", "false");
        noFastMap.setProperty("ferritecore.replace_property_map", "true");
        noFastMap.setProperty("ferritecore.compact_fastmap", "true");
        noFastMap.setProperty("ferritecore.populate_neighbor_table", "true");
        var disabledFastMap = new UpstreamFeaturePolicy(noFastMap, true, Set.of());
        assertFalse(disabledFastMap.enabledFeature("ferritecore.replace_property_map"));
        assertFalse(disabledFastMap.enabledFeature("ferritecore.compact_fastmap"));
        assertFalse(disabledFastMap.enabledFeature("ferritecore.populate_neighbor_table"));
    }

    @Test void fastMapSubOptionsHonorIndividualDisableWhileFastMapEnabled() {
        Properties props = new Properties();
        props.setProperty("ferritecore.fastmap", "true");
        props.setProperty("ferritecore.replace_property_map", "false");
        props.setProperty("ferritecore.compact_fastmap", "false");
        props.setProperty("ferritecore.populate_neighbor_table", "false");
        var policy = new UpstreamFeaturePolicy(props, true, Set.of());
        assertTrue(policy.enabledFeature("ferritecore.fastmap"));
        assertFalse(policy.enabledFeature("ferritecore.replace_property_map"));
        assertFalse(policy.enabledFeature("ferritecore.compact_fastmap"));
        assertFalse(policy.enabledFeature("ferritecore.populate_neighbor_table"));

        props.setProperty("ferritecore.compact_fastmap", "true");
        var withCompact = new UpstreamFeaturePolicy(props, true, Set.of());
        assertFalse(withCompact.enabledFeature("ferritecore.replace_property_map"));
        assertTrue(withCompact.enabledFeature("ferritecore.compact_fastmap"));
        assertFalse(withCompact.enabledFeature("ferritecore.populate_neighbor_table"));
    }

    @Test void dev3NewModernFixFeaturesRespectSideAndIrisVeto() {
        var serverPolicy = new UpstreamFeaturePolicy(new Properties(), false, Set.of());
        assertTrue(serverPolicy.enabled(MF + "perf.potential_spawns_alloc.PotentialSpawnsMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.potential_spawns_alloc.ForgeEventFactoryMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.skip_enclosed_water_ticks.LevelChunkMixin"));
        assertTrue(serverPolicy.enabled(MF + "perf.attribute_supplier_dedup.AttributeSupplierMixin"));
        assertTrue(serverPolicy.enabled(MF + "bugfix.concurrency.MappedRegistryMixin"));
        assertTrue(serverPolicy.enabled(MF + "bugfix.concurrency.NamespacedWrapperMixin"));
        assertFalse(serverPolicy.enabled(MF + "bugfix.ender_dragon_leak.EnderDragonRendererMixin"));
        assertFalse(serverPolicy.enabled(MF + "bugfix.ender_dragon_leak.DragonModelAccessor"));

        var clientIrisPolicy = new UpstreamFeaturePolicy(new Properties(), true, Set.of("iris"));
        assertTrue(clientIrisPolicy.enabled(MF + "bugfix.ender_dragon_leak.EnderDragonRendererMixin"));
        assertTrue(clientIrisPolicy.enabled(MF + "bugfix.ender_dragon_leak.DragonModelAccessor"));
        assertFalse(clientIrisPolicy.enabled(IF + "FastBufferUploadMixin"));
        assertTrue(clientIrisPolicy.enabled(IF + "FastFontLookupMixin"));
    }

    @Test void nullSafetyMalformedNamesAndStatusSnapshotsWorkWithoutFMLLoader() {
        var policy = new UpstreamFeaturePolicy(null, false, null);
        assertEquals("", policy.featureKey(null));
        assertEquals("", policy.featureKey(""));
        assertEquals("", policy.featureKey(MF + "SingleSegment"));
        assertFalse(policy.enabledFeature(null));
        assertFalse(policy.isClient());
        assertFalse(policy.isStandaloneConflict("ferritecore"));
        assertTrue(policy.installedCompatMods().isEmpty());

        var states = policy.effectiveStates();
        assertFalse(states.isEmpty());
        assertEquals(Boolean.TRUE, states.get("ferritecore.fastmap"));
        assertEquals(Boolean.FALSE, states.get("modernfix.ender_dragon_leak"));
        assertThrows(UnsupportedOperationException.class, () -> states.put("fake.key", true));
        assertTrue(policy.componentSummary("immediatelyfast").contains("client only"));

        // Static plugin read-only helpers must be safe in unit tests without FMLLoader.
        assertNotNull(UpstreamMixinPlugin.selectionSummary());
        assertNotNull(UpstreamMixinPlugin.effectiveFeatureStates());
        assertNotNull(UpstreamMixinPlugin.installedCompatMods());
        assertNotNull(UpstreamMixinPlugin.statusReport());
    }
}
