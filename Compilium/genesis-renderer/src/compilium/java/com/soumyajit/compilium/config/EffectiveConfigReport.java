package com.soumyajit.compilium.config;

import com.soumyajit.compilium.compatibility.FeatureCompatibilityRegistry;
import com.soumyajit.compilium.compatibility.ModCompatibility;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Reports effective configuration state by distinguishing configured (committed),
 * enabled (live effective), compatibility-restricted, restart-required,
 * temporarily overridden (by CAIE), and actually active features.
 */
public final class EffectiveConfigReport {
    public record Entry(
            String key,
            String featureId,
            boolean configured,
            boolean enabled,
            boolean compatibilityRestricted,
            boolean restartRequired,
            boolean temporarilyOverridden,
            boolean actuallyActive,
            String reason
    ) { }

    private EffectiveConfigReport() { }

    public static List<Entry> evaluateCoreOptimizations(
            CompiliumConfigSnapshot committed,
            CompiliumConfigSnapshot effective,
            Set<String> pendingRestartKeys,
            ModCompatibility.EnvironmentSnapshot env,
            Set<String> temporarilyOverriddenKeys
    ) {
        Objects.requireNonNull(committed, "committed");
        Objects.requireNonNull(effective, "effective");
        Set<String> pending = pendingRestartKeys != null ? pendingRestartKeys : Set.of();
        Set<String> overridden = temporarilyOverriddenKeys != null ? temporarilyOverriddenKeys : Set.of();
        ModCompatibility.OculusState oculus = env != null ? env.oculusState() : ModCompatibility.OculusState.ABSENT;

        List<Entry> out = new ArrayList<>(CompiliumConfigService.RECOMMENDED_OPTIMIZATION_KEYS.size());
        for (String key : CompiliumConfigService.RECOMMENDED_OPTIMIZATION_KEYS) {
            boolean cfg = committed.getBoolean(key);
            boolean eff = effective.getBoolean(key);
            String featureId = featureIdForKey(key);
            FeatureCompatibilityRegistry.FeatureStatus status = FeatureCompatibilityRegistry.evaluate(
                    featureId, cfg, eff, false, true, true, oculus, env);
            boolean restricted = eff && !status.effective();
            boolean restartReq = pending.contains(key);
            boolean tempOverride = overridden.contains(key);
            boolean active = status.effective();
            out.add(new Entry(key, featureId, cfg, eff, restricted, restartReq, tempOverride, active, status.disableReason()));
        }
        return List.copyOf(out);
    }

    private static String featureIdForKey(String key) {
        return switch (key) {
            case "optimization.skipEmptyParticleBuckets" -> "skip_empty_particle_buckets";
            case "optimization.particleProviderCache" -> "particle_provider_cache";
            case "optimization.entityCullingNoAlloc" -> "entity_culling_no_alloc";
            case "optimization.blockEntityDistanceNoAlloc" -> "block_entity_distance_no_alloc";
            case "optimization.fontWidthCache" -> "font_width_cache";
            case "optimization.stringSplitterWidthNoAlloc" -> "string_splitter_width_no_alloc";
            case "optimization.stringSplitterExtendedNoAlloc" -> "string_splitter_extended_no_alloc";
            case "optimization.entityNameTagNoAlloc" -> "entity_name_tag_no_alloc";
            default -> key;
        };
    }
}
