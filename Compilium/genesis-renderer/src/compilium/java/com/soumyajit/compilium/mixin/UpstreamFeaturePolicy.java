package com.soumyajit.compilium.mixin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/** Immutable startup preferences and compatibility decisions for source-integrated modules. */
public final class UpstreamFeaturePolicy {
    private static final Map<String, Boolean> DEFAULTS = Map.ofEntries(
            // ImmediatelyFast (client-only)
            Map.entry("immediatelyfast", true),
            Map.entry("immediatelyfast.fast_font_lookup", true),
            Map.entry("immediatelyfast.fast_buffer_upload", true),
            Map.entry("immediatelyfast.fast_text_drawer", true),
            Map.entry("immediatelyfast.font_atlas_resizing", true),
            // FerriteCore 6.0.1
            Map.entry("ferritecore", true),
            Map.entry("ferritecore.blockstatecache", true),
            Map.entry("ferritecore.fastmap", true),
            Map.entry("ferritecore.replace_property_map", true),
            Map.entry("ferritecore.compact_fastmap", false),
            Map.entry("ferritecore.populate_neighbor_table", false),
            Map.entry("ferritecore.mrl", true),
            Map.entry("ferritecore.modelsides", false),
            Map.entry("ferritecore.predicates", true),
            Map.entry("ferritecore.dedupbakedquad", true),
            Map.entry("ferritecore.dedupmultipart", true),
            // ModernFix 5.28
            Map.entry("modernfix", true),
            Map.entry("modernfix.tag_id_caching", true),
            Map.entry("modernfix.forge_registry_lambda", true),
            Map.entry("modernfix.mojang_registry_size", true),
            Map.entry("modernfix.registry_ops_cme", true),
            Map.entry("modernfix.fast_registry_validation", true),
            Map.entry("modernfix.fast_forge_dummies", true),
            Map.entry("modernfix.remove_biome_temperature_cache", true),
            Map.entry("modernfix.deduplicate_wall_shapes", true),
            Map.entry("modernfix.compact_bit_storage", true),
            Map.entry("modernfix.cache_blockstate_cache_arrays", true),
            Map.entry("modernfix.fix_loop_spin_waiting", true),
            Map.entry("modernfix.potential_spawns_alloc", true),
            Map.entry("modernfix.skip_enclosed_water_ticks", true),
            Map.entry("modernfix.attribute_supplier_dedup", true),
            Map.entry("modernfix.concurrency", true),
            Map.entry("modernfix.cache_profile_texture_url", true),
            Map.entry("modernfix.model_optimizations", true),
            Map.entry("modernfix.compact_entity_models", true),
            Map.entry("modernfix.model_data_manager_cme", true),
            Map.entry("modernfix.ender_dragon_leak", true));

    private static final Set<String> CLIENT_ONLY_KEYS = Set.of(
            "ferritecore.mrl",
            "ferritecore.modelsides",
            "ferritecore.predicates",
            "ferritecore.dedupbakedquad",
            "ferritecore.dedupmultipart",
            "modernfix.cache_profile_texture_url",
            "modernfix.model_optimizations",
            "modernfix.compact_entity_models",
            "modernfix.model_data_manager_cme",
            "modernfix.ender_dragon_leak");

    private final Properties preferences = new Properties();
    private final boolean client;
    private final Set<String> installed;

    public UpstreamFeaturePolicy(Properties preferences, boolean client, Set<String> installed) {
        if (preferences != null) {
            this.preferences.putAll(preferences);
        }
        this.client = client;
        this.installed = installed == null ? Set.of() : Set.copyOf(installed);
    }

    public String featureKey(String mixinClass) {
        if (mixinClass == null || mixinClass.isEmpty()) return "";
        if (mixinClass.contains(".immediatelyfast.mixin.")) {
            if (mixinClass.endsWith(".FastFontLookupMixin")) return "immediatelyfast.fast_font_lookup";
            if (mixinClass.endsWith(".FastBufferUploadMixin")) return "immediatelyfast.fast_buffer_upload";
            if (mixinClass.endsWith(".FastTextDrawerMixin")) return "immediatelyfast.fast_text_drawer";
            if (mixinClass.endsWith(".FontSetAccessor")) return "immediatelyfast.fast_text_drawer";
            if (mixinClass.endsWith(".FontAtlasResizeMixin")) return "immediatelyfast.font_atlas_resizing";
            return "";
        }
        if (mixinClass.contains(".ferritecore.mixin.")) {
            String suffix = mixinClass.substring(mixinClass.indexOf(".ferritecore.mixin.") + ".ferritecore.mixin.".length());
            String[] parts = suffix.split("\\.");
            return parts.length >= 1 && !parts[0].isEmpty() ? "ferritecore." + parts[0] : "";
        }
        if (mixinClass.contains(".modernfix.mixin.")) {
            String suffix = mixinClass.substring(mixinClass.indexOf(".modernfix.mixin.") + ".modernfix.mixin.".length());
            String[] parts = suffix.split("\\.");
            return parts.length >= 2 && !parts[1].isEmpty() ? "modernfix." + parts[1] : "";
        }
        return "";
    }

    public boolean enabled(String mixinClass) {
        return enabledFeature(featureKey(mixinClass));
    }

    public boolean enabledFeature(String key) {
        if (key == null || !DEFAULTS.containsKey(key) || !key.contains(".")) return false;
        String component = key.substring(0, key.indexOf('.'));
        if (installed.contains(component) || !configured(component) || !configured(key)) return false;
        if (!client && (component.equals("immediatelyfast") || CLIENT_ONLY_KEYS.contains(key))) return false;
        if (key.equals("immediatelyfast.fast_buffer_upload")
                && (installed.contains("oculus") || installed.contains("iris"))) {
            return false;
        }
        if (key.equals("ferritecore.replace_property_map")
                || key.equals("ferritecore.compact_fastmap")
                || key.equals("ferritecore.populate_neighbor_table")) {
            return configured("ferritecore.fastmap") && configured(key);
        }
        return true;
    }

    private boolean configured(String key) {
        String value = preferences.getProperty(key, "").trim();
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        return DEFAULTS.getOrDefault(key, false);
    }

    public boolean isClient() {
        return client;
    }

    public Set<String> installedCompatMods() {
        return installed;
    }

    public boolean isStandaloneConflict(String component) {
        return component != null && installed.contains(component);
    }

    /** Returns an immutable sorted snapshot of every feature key mapped to its effective enabled state. */
    public Map<String, Boolean> effectiveStates() {
        Map<String, Boolean> snapshot = new LinkedHashMap<>();
        for (String key : new TreeSet<>(DEFAULTS.keySet())) {
            if (key.contains(".")) {
                snapshot.put(key, enabledFeature(key));
            }
        }
        return Collections.unmodifiableMap(snapshot);
    }

    public String componentSummary(String component) {
        return moduleSummary(component);
    }

    public String summary() {
        return "IF " + moduleSummary("immediatelyfast") + " | FC " + moduleSummary("ferritecore")
                + " | MF " + moduleSummary("modernfix");
    }

    private String moduleSummary(String component) {
        if (installed.contains(component)) return "standalone";
        if (!configured(component)) return "off";
        if (!client && component.equals("immediatelyfast")) return "client only";
        long selected = DEFAULTS.keySet().stream()
                .filter(key -> key.startsWith(component + ".") && enabledFeature(key)).count();
        long total = DEFAULTS.keySet().stream().filter(key -> key.startsWith(component + ".")).count();
        return selected + "/" + total + " features";
    }

    public static Map<String, Boolean> defaults() {
        return DEFAULTS;
    }
}
