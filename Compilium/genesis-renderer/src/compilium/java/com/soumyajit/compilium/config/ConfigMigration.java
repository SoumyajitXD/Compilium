package com.soumyajit.compilium.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Migrates older Compilium config snapshots (v0 / v1 / v2) to the current v3 schema,
 * preserving user settings, normalizing legacy keys, upgrading untouched legacy
 * all-false optimization defaults, and initializing missing defaults.
 */
public final class ConfigMigration {
    public static final int CURRENT_VERSION = 3;
    public static final String VERSION_KEY = "general.configVersion";

    public static final List<String> CORE_OPTIMIZATION_KEYS = List.of(
            "optimization.skipEmptyParticleBuckets",
            "optimization.particleProviderCache",
            "optimization.entityCullingNoAlloc",
            "optimization.blockEntityDistanceNoAlloc",
            "optimization.fontWidthCache",
            "optimization.stringSplitterWidthNoAlloc",
            "optimization.stringSplitterExtendedNoAlloc",
            "optimization.entityNameTagNoAlloc"
    );

    public record MigrationResult(
            int fromVersion,
            int toVersion,
            Map<String, Object> migratedConfig,
            List<String> migratedKeys,
            List<String> initializedDefaults,
            boolean changed
    ) { }

    private static final Map<String, String> LEGACY_KEY_ALIASES = Map.ofEntries(
            Map.entry("diagnostics.enabled", "general.developmentDiagnostics"),
            Map.entry("diagnostics.overlay", "general.overlay"),
            Map.entry("general.enableAdaptive", "adaptive.enabled"),
            Map.entry("adaptive.particleBudget", "adaptive.allowAmbientParticles"),
            Map.entry("adaptive.entityDistance", "adaptive.allowEntityDistance"),
            Map.entry("adaptive.cloudDistance", "adaptive.allowCloudDistance"),
            Map.entry("adaptive.sectionDistance", "adaptive.allowSectionDistance"),
            Map.entry("adaptive.entityShadows", "adaptive.allowEntityShadows"),
            Map.entry("adaptive.blockEntityDistance", "adaptive.allowBlockEntityDistance"),
            Map.entry("adaptive.textureAnimations", "adaptive.allowTextureAnimations"),
            Map.entry("adaptive.ambientTicks", "adaptive.allowAmbientTicks")
    );

    private static final Map<String, Object> V2_DEFAULTS;

    static {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put(VERSION_KEY, CURRENT_VERSION);
        defaults.put("general.developmentDiagnostics", false);
        defaults.put("general.profile", "BALANCED");
        defaults.put("general.overlay", false);

        defaults.put("optimization.skipEmptyParticleBuckets", true);
        defaults.put("optimization.particleProviderCache", true);
        defaults.put("optimization.entityCullingNoAlloc", true);
        defaults.put("optimization.blockEntityDistanceNoAlloc", true);
        defaults.put("optimization.fontWidthCache", true);
        defaults.put("optimization.stringSplitterWidthNoAlloc", true);
        defaults.put("optimization.stringSplitterExtendedNoAlloc", true);
        defaults.put("optimization.entityNameTagNoAlloc", true);

        defaults.put("adaptive.camlEnabled", true);
        defaults.put("adaptive.enabled", false);
        defaults.put("adaptive.targetFps", 60);
        defaults.put("adaptive.persistLearning", false);
        defaults.put("adaptive.allowExploration", true);
        defaults.put("adaptive.maxQualityBudgetOverride", -1.0);
        defaults.put("adaptive.tailLatencyWeightOverride", -1.0);
        defaults.put("adaptive.allowDiagnosticThrottling", false);
        defaults.put("adaptive.allowAmbientParticles", false);
        defaults.put("adaptive.minimumAmbientParticleBudget", 64);
        defaults.put("adaptive.allowEntityDistance", false);
        defaults.put("adaptive.minimumEntityDistance", 0.50);
        defaults.put("adaptive.allowCloudDistance", false);
        defaults.put("adaptive.minimumCloudChunks", 2);
        defaults.put("adaptive.allowSectionDistance", false);
        defaults.put("adaptive.minimumSectionScale", 0.70);
        defaults.put("adaptive.allowEntityShadows", false);
        defaults.put("adaptive.allowBlockEntityDistance", false);
        defaults.put("adaptive.minimumBlockEntityScale", 0.55);
        defaults.put("adaptive.allowTextureAnimations", false);
        defaults.put("adaptive.maxTextureAnimationInterval", 4);
        defaults.put("adaptive.allowAmbientTicks", false);
        defaults.put("adaptive.minimumAmbientTickScale", 0.35);

        defaults.put("rendering.entityScale", 1.0);
        defaults.put("rendering.hostileEntityScale", 1.0);
        defaults.put("rendering.passiveEntityScale", 1.0);
        defaults.put("rendering.ambientEntityScale", 1.0);
        defaults.put("rendering.projectileEntityScale", 1.0);
        defaults.put("rendering.itemEntityScale", 1.0);
        defaults.put("rendering.miscEntityScale", 1.0);
        defaults.put("rendering.entityDistanceExemptions", List.of());
        defaults.put("rendering.blockEntityDistanceCap", 0);
        defaults.put("rendering.limitCosmeticParticles", false);
        defaults.put("rendering.cosmeticParticleBudget", 128);
        defaults.put("rendering.blockEntityDistanceExemptions", List.of());

        defaults.put("protected.particleBudget", false);
        defaults.put("protected.entityDistance", false);
        defaults.put("protected.cloudDistance", false);
        defaults.put("protected.sectionDistance", false);
        defaults.put("protected.entityShadows", false);
        defaults.put("protected.blockEntityDistance", false);
        defaults.put("protected.textureAnimations", false);
        defaults.put("protected.ambientTicks", false);

        V2_DEFAULTS = Collections.unmodifiableMap(defaults);
    }

    private ConfigMigration() { }

    public static Map<String, Object> v2Defaults() {
        return V2_DEFAULTS;
    }

    public static int detectVersion(Map<String, Object> flatConfig) {
        if (flatConfig == null) return 0;
        Object raw = flatConfig.get(VERSION_KEY);
        if (raw instanceof Number n) {
            return Math.max(0, n.intValue());
        }
        if (raw instanceof String s) {
            try {
                return Math.max(0, Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** Copy nested collections as well as the outer map. Callers may retain and
     * mutate their input after migration, including exemption lists. */
    private static Map<String, Object> immutableCopy(Map<String, Object> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, immutableValue(value)));
        return Collections.unmodifiableMap(result);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object entry : list) copy.add(immutableValue(entry));
            return Collections.unmodifiableList(copy);
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((key, entry) -> copy.put(key, immutableValue(entry)));
            return Collections.unmodifiableMap(copy);
        }
        return value;
    }

    /**
     * Migrates a dotted-key configuration map from v0, v1, or v2 to v3.
     * Existing user values are always preserved over defaults and legacy aliases,
     * except when upgrading from schema {@code < 3} with all 8 core optimization
     * switches set to {@code false} (the untouched pre-V1.1.0 default signature).
     */
    public static MigrationResult migrate(Map<String, Object> sourceConfig) {
        return migrate(sourceConfig, detectVersion(sourceConfig));
    }

    public static MigrationResult migrate(Map<String, Object> sourceConfig, int explicitFromVersion) {
        Objects.requireNonNull(sourceConfig, "sourceConfig");
        int fromVersion = Math.max(0, explicitFromVersion);
        Map<String, Object> out = new LinkedHashMap<>(sourceConfig);
        // A newer schema may have redefined keys or defaults. Leave it entirely
        // untouched rather than silently downgrading or rewriting its contents.
        if (fromVersion > CURRENT_VERSION) {
            return new MigrationResult(fromVersion, fromVersion,
                    immutableCopy(out), List.of(), List.of(), false);
        }
        List<String> migratedKeys = new ArrayList<>();
        List<String> initializedDefaults = new ArrayList<>();
        boolean changed = fromVersion < CURRENT_VERSION;

        // Step 1: Migrate legacy v0/v1 key aliases without overwriting explicit modern keys.
        for (Map.Entry<String, String> alias : LEGACY_KEY_ALIASES.entrySet()) {
            String legacyKey = alias.getKey();
            String modernKey = alias.getValue();
            if (out.containsKey(legacyKey)) {
                Object legacyValue = out.remove(legacyKey);
                if (!out.containsKey(modernKey) && legacyValue != null) {
                    out.put(modernKey, legacyValue);
                }
                migratedKeys.add(legacyKey + " -> " + modernKey);
                changed = true;
            }
        }

        // Step 2: Upgrade untouched legacy v0/v1/v2 optimization defaults (all 8 explicitly false)
        // to the v3 default (true). If only a subset are false, treat them as explicit user choices.
        if (fromVersion < 3 && isAllCoreOptimizationsFalse(out)) {
            for (String key : CORE_OPTIMIZATION_KEYS) {
                out.put(key, Boolean.TRUE);
                migratedKeys.add(key + " (legacy false -> true)");
            }
            changed = true;
        }

        // Step 3: Normalize general.profile if it was an unknown/legacy string.
        Object profileObj = out.get("general.profile");
        if (profileObj instanceof String profileStr) {
            int targetFps = out.get("adaptive.targetFps") instanceof Number n ? n.intValue() : 60;
            PerformanceProfile resolved = PerformanceProfile.fromNameOrTarget(profileStr.trim(), targetFps);
            if (!resolved.name().equals(profileStr)) {
                out.put("general.profile", resolved.name());
                migratedKeys.add("general.profile");
                changed = true;
            }
        }

        // Step 4: Initialize any missing defaults.
        for (Map.Entry<String, Object> def : V2_DEFAULTS.entrySet()) {
            if (!out.containsKey(def.getKey())) {
                out.put(def.getKey(), def.getValue());
                initializedDefaults.add(def.getKey());
                changed = true;
            }
        }

        // Step 5: Stamp current schema version.
        if (!Integer.valueOf(CURRENT_VERSION).equals(out.get(VERSION_KEY))) {
            out.put(VERSION_KEY, CURRENT_VERSION);
            changed = true;
        }

        return new MigrationResult(
                fromVersion,
                CURRENT_VERSION,
                immutableCopy(out),
                List.copyOf(migratedKeys),
                List.copyOf(initializedDefaults),
                changed
        );
    }

    private static boolean isAllCoreOptimizationsFalse(Map<String, Object> map) {
        for (String key : CORE_OPTIMIZATION_KEYS) {
            if (!map.containsKey(key)) {
                return false;
            }
            Object raw = map.get(key);
            if (raw instanceof Boolean b) {
                if (b) return false;
            } else if (raw instanceof String s) {
                if (!"false".equalsIgnoreCase(s.trim())) return false;
            } else {
                return false;
            }
        }
        return true;
    }
}
