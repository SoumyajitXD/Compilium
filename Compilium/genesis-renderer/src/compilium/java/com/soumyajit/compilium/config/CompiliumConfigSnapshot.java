package com.soumyajit.compilium.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Immutable, typed snapshot of Compilium-owned configuration.
 * All collections are defensively copied and unmodifiable.
 */
public final class CompiliumConfigSnapshot {
    private static final CompiliumConfigSnapshot DEFAULTS = new CompiliumConfigSnapshot(
            CompiliumConfigSchema.CURRENT_SCHEMA_VERSION,
            0L,
            CompiliumConfigSchema.defaultsMap(),
            Map.of()
    );

    private final int schemaVersion;
    private final long revision;
    private final Map<String, Object> values;
    private final Map<String, String> unknownFields;

    private CompiliumConfigSnapshot(
            int schemaVersion,
            long revision,
            Map<String, Object> values,
            Map<String, String> unknownFields
    ) {
        this.schemaVersion = schemaVersion;
        this.revision = revision;
        Map<String, Object> copy = new LinkedHashMap<>(values.size());
        for (Map.Entry<String, Object> e : values.entrySet()) {
            Object v = e.getValue();
            if (v instanceof List<?> list) {
                List<String> strList = list.stream().map(String::valueOf).toList();
                copy.put(e.getKey(), List.copyOf(strList));
            } else {
                copy.put(e.getKey(), v);
            }
        }
        this.values = Collections.unmodifiableMap(copy);
        this.unknownFields = Collections.unmodifiableMap(new TreeMap<>(unknownFields));
    }

    public static CompiliumConfigSnapshot defaults() {
        return DEFAULTS;
    }

    public static CompiliumConfigSnapshot validated(
            int schemaVersion,
            long revision,
            Map<String, Object> values,
            Map<String, String> unknownFields
    ) {
        Objects.requireNonNull(values, "values");
        Map<String, Object> normalized = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        for (Map.Entry<String, Object> e : values.entrySet()) {
            if (CompiliumConfigSchema.isKnownKey(e.getKey()) && e.getValue() != null) {
                Object val = e.getValue();
                if (val instanceof List<?> list) {
                    val = List.copyOf(list.stream().map(String::valueOf).toList());
                }
                normalized.put(e.getKey(), val);
            }
        }
        normalized.put("general.configVersion", schemaVersion);
        CompiliumConfigSchema.validate(normalized);
        return new CompiliumConfigSnapshot(
                schemaVersion,
                revision,
                normalized,
                unknownFields == null ? Map.of() : unknownFields
        );
    }

    public static CompiliumConfigSnapshot fromTransactionSnapshot(ConfigTransactions.Snapshot tx, long revision) {
        Objects.requireNonNull(tx, "tx");
        Map<String, Object> parsed = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
        Map<String, String> unknown = new TreeMap<>();
        List<String> errors = new java.util.ArrayList<>();
        for (Map.Entry<String, String> entry : tx.values().entrySet()) {
            CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(entry.getKey());
            if (def == null) {
                unknown.put(entry.getKey(), entry.getValue());
                continue;
            }
            try {
                parsed.put(entry.getKey(), CompiliumConfigSchema.parseValue(def, entry.getValue()));
            } catch (IllegalArgumentException ex) {
                errors.add(ex.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            throw new CompiliumConfigSchema.ValidationException(errors);
        }
        parsed.put("general.configVersion", tx.schema());
        CompiliumConfigSchema.validate(parsed);
        return new CompiliumConfigSnapshot(tx.schema(), revision, parsed, unknown);
    }

    public ConfigTransactions.Snapshot toTransactionSnapshot() {
        Map<String, String> encoded = new TreeMap<>();
        for (Map.Entry<String, String> u : unknownFields.entrySet()) {
            encoded.put(u.getKey(), u.getValue());
        }
        for (CompiliumConfigSchema.SettingDefinition def : CompiliumConfigSchema.definitions()) {
            Object val = values.get(def.key());
            encoded.put(def.key(), CompiliumConfigSchema.encodeValue(def, val));
        }
        return new ConfigTransactions.Snapshot(schemaVersion, encoded);
    }

    public CompiliumConfigSnapshot withRevision(long newRevision) {
        return new CompiliumConfigSnapshot(schemaVersion, newRevision, values, unknownFields);
    }

    public CompiliumConfigSnapshot withAppliedEffectivePolicies(CompiliumConfigSnapshot committed) {
        Objects.requireNonNull(committed, "committed");
        Map<String, Object> merged = new LinkedHashMap<>(values);
        for (CompiliumConfigSchema.SettingDefinition def : CompiliumConfigSchema.definitions()) {
            if (def.applyPolicy() != CompiliumConfigSchema.ApplyPolicy.RESTART_REQUIRED) {
                merged.put(def.key(), committed.values.get(def.key()));
            }
        }
        return new CompiliumConfigSnapshot(committed.schemaVersion, committed.revision, merged, committed.unknownFields);
    }

    public int schemaVersion() { return schemaVersion; }
    public long revision() { return revision; }
    public Map<String, Object> asMap() { return values; }
    public Map<String, String> unknownFields() { return unknownFields; }

    public Object getRaw(String key) { return values.get(key); }
    public boolean getBoolean(String key) { return (Boolean) values.get(key); }
    public int getInt(String key) { return (Integer) values.get(key); }
    public double getDouble(String key) { return (Double) values.get(key); }
    public String getString(String key) { return (String) values.get(key); }
    @SuppressWarnings("unchecked")
    public List<String> getStringList(String key) { return (List<String>) values.get(key); }

    // General & Diagnostics
    public int configVersion() { return getInt("general.configVersion"); }
    public String performanceProfile() { return getString("general.profile"); }
    public int targetFps() { return getInt("adaptive.targetFps"); }
    public boolean developmentDiagnostics() { return getBoolean("general.developmentDiagnostics"); }
    public boolean overlayEnabled() { return getBoolean("general.overlay"); }

    // Performance (quality-preserving)
    public boolean skipEmptyParticleBuckets() { return getBoolean("optimization.skipEmptyParticleBuckets"); }
    public boolean particleProviderCache() { return getBoolean("optimization.particleProviderCache"); }
    public boolean entityCullingNoAlloc() { return getBoolean("optimization.entityCullingNoAlloc"); }
    public boolean blockEntityDistanceNoAlloc() { return getBoolean("optimization.blockEntityDistanceNoAlloc"); }
    public boolean fontWidthCache() { return getBoolean("optimization.fontWidthCache"); }
    public boolean stringSplitterWidthNoAlloc() { return getBoolean("optimization.stringSplitterWidthNoAlloc"); }
    public boolean stringSplitterExtendedNoAlloc() { return getBoolean("optimization.stringSplitterExtendedNoAlloc"); }
    public boolean entityNameTagNoAlloc() { return getBoolean("optimization.entityNameTagNoAlloc"); }

    // Quality (manual trade-offs)
    public double entityRenderScale() { return getDouble("rendering.entityScale"); }
    public double hostileEntityRenderScale() { return getDouble("rendering.hostileEntityScale"); }
    public double passiveEntityRenderScale() { return getDouble("rendering.passiveEntityScale"); }
    public double ambientEntityRenderScale() { return getDouble("rendering.ambientEntityScale"); }
    public double projectileEntityRenderScale() { return getDouble("rendering.projectileEntityScale"); }
    public double itemEntityRenderScale() { return getDouble("rendering.itemEntityScale"); }
    public double miscEntityRenderScale() { return getDouble("rendering.miscEntityScale"); }
    public List<String> entityDistanceExemptions() { return getStringList("rendering.entityDistanceExemptions"); }
    public int blockEntityRenderCap() { return getInt("rendering.blockEntityDistanceCap"); }
    public List<String> blockEntityDistanceExemptions() { return getStringList("rendering.blockEntityDistanceExemptions"); }
    public boolean cosmeticParticleLimit() { return getBoolean("rendering.limitCosmeticParticles"); }
    public int cosmeticParticleBudget() { return getInt("rendering.cosmeticParticleBudget"); }

    // Adaptive Engine
    public boolean camlEnabled() { return getBoolean("adaptive.camlEnabled"); }
    public boolean adaptiveEnabled() { return getBoolean("adaptive.enabled"); }
    public boolean persistLearning() { return getBoolean("adaptive.persistLearning"); }
    public boolean allowExploration() { return getBoolean("adaptive.allowExploration"); }
    public double maxQualityBudgetOverride() { return getDouble("adaptive.maxQualityBudgetOverride"); }
    public double tailLatencyWeightOverride() { return getDouble("adaptive.tailLatencyWeightOverride"); }
    public boolean allowDiagnosticThrottling() { return getBoolean("adaptive.allowDiagnosticThrottling"); }
    public boolean allowAdaptiveParticles() { return getBoolean("adaptive.allowAmbientParticles"); }
    public int minAdaptiveParticleBudget() { return getInt("adaptive.minimumAmbientParticleBudget"); }
    public boolean allowAdaptiveEntityDistance() { return getBoolean("adaptive.allowEntityDistance"); }
    public double minAdaptiveEntityDistance() { return getDouble("adaptive.minimumEntityDistance"); }
    public boolean allowAdaptiveCloudDistance() { return getBoolean("adaptive.allowCloudDistance"); }
    public int minAdaptiveCloudChunks() { return getInt("adaptive.minimumCloudChunks"); }
    public boolean allowAdaptiveSectionDistance() { return getBoolean("adaptive.allowSectionDistance"); }
    public double minAdaptiveSectionScale() { return getDouble("adaptive.minimumSectionScale"); }
    public boolean allowAdaptiveEntityShadows() { return getBoolean("adaptive.allowEntityShadows"); }
    public boolean allowAdaptiveBlockEntityDistance() { return getBoolean("adaptive.allowBlockEntityDistance"); }
    public double minAdaptiveBlockEntityScale() { return getDouble("adaptive.minimumBlockEntityScale"); }
    public boolean allowAdaptiveTextureAnimations() { return getBoolean("adaptive.allowTextureAnimations"); }
    public int maxAdaptiveTextureInterval() { return getInt("adaptive.maxTextureAnimationInterval"); }
    public boolean allowAdaptiveAmbientTicks() { return getBoolean("adaptive.allowAmbientTicks"); }
    public double minAdaptiveAmbientTickScale() { return getDouble("adaptive.minimumAmbientTickScale"); }

    // Locks
    public boolean protectParticleBudget() { return getBoolean("protected.particleBudget"); }
    public boolean protectEntityDistance() { return getBoolean("protected.entityDistance"); }
    public boolean protectCloudDistance() { return getBoolean("protected.cloudDistance"); }
    public boolean protectSectionDistance() { return getBoolean("protected.sectionDistance"); }
    public boolean protectEntityShadows() { return getBoolean("protected.entityShadows"); }
    public boolean protectBlockEntityDistance() { return getBoolean("protected.blockEntityDistance"); }
    public boolean protectTextureAnimations() { return getBoolean("protected.textureAnimations"); }
    public boolean protectAmbientTicks() { return getBoolean("protected.ambientTicks"); }

    // Extras
    public boolean weatherParticlesEnabled() { return getBoolean("extras.weatherParticlesEnabled"); }
    public boolean entityShadowsEnabled() { return getBoolean("extras.entityShadowsEnabled"); }
    public boolean textureAnimationsEnabled() { return getBoolean("extras.textureAnimationsEnabled"); }
    public boolean ambientParticlesEnabled() { return getBoolean("extras.ambientParticlesEnabled"); }
    public boolean smokeParticlesEnabled() { return getBoolean("extras.smokeParticlesEnabled"); }
    public boolean explosionParticlesEnabled() { return getBoolean("extras.explosionParticlesEnabled"); }
    public boolean potionParticlesEnabled() { return getBoolean("extras.potionParticlesEnabled"); }
    public boolean fireworkParticlesEnabled() { return getBoolean("extras.fireworkParticlesEnabled"); }
    public boolean portalParticlesEnabled() { return getBoolean("extras.portalParticlesEnabled"); }
    public int particleDistanceCap() { return getInt("extras.particleDistanceCap"); }
    public int cloudDistanceChunks() { return getInt("extras.cloudDistanceChunks"); }
    public boolean zoomEnabled() { return getBoolean("extras.zoomEnabled"); }
    public double zoomFactor() { return getDouble("extras.zoomFactor"); }
    public boolean showCoordinates() { return getBoolean("extras.showCoordinates"); }
    public boolean showClock() { return getBoolean("extras.showClock"); }
    public boolean fpsOverlayEnabled() { return getBoolean("extras.fpsOverlayEnabled"); }
    public String hudMode() { return getString("extras.hudMode"); }
    public String hudPosition() { return getString("extras.hudPosition"); }
    public int hudOffsetX() { return getInt("extras.hudOffsetX"); }
    public int hudOffsetY() { return getInt("extras.hudOffsetY"); }
    public double hudScale() { return getDouble("extras.hudScale"); }
    public String hudTextColor() { return getString("extras.hudTextColor"); }
    public boolean hudDynamicColor() { return getBoolean("extras.hudDynamicColor"); }
    public boolean hudBackgroundVisible() { return getBoolean("extras.hudBackgroundVisible"); }
    public double hudBackgroundOpacity() { return getDouble("extras.hudBackgroundOpacity"); }
    public boolean hudTextShadow() { return getBoolean("extras.hudTextShadow"); }
    public boolean hudBrandingVisible() { return getBoolean("extras.hudBrandingVisible"); }
    public boolean hudShowAverageFps() { return getBoolean("extras.hudShowAverageFps"); }
    public boolean hudShowOnePercentLow() { return getBoolean("extras.hudShowOnePercentLow"); }
    public boolean hudShowPointOnePercentLow() { return getBoolean("extras.hudShowPointOnePercentLow"); }
    public boolean hudShowFrameTime() { return getBoolean("extras.hudShowFrameTime"); }
    public boolean hudShowPercentiles() { return getBoolean("extras.hudShowPercentiles"); }
    public boolean hudShowAdaptiveStatus() { return getBoolean("extras.hudShowAdaptiveStatus"); }
    public boolean hudShowOptimizations() { return getBoolean("extras.hudShowOptimizations"); }
    public boolean hudGraphVisible() { return getBoolean("extras.hudGraphVisible"); }
    public int hudGraphLength() { return getInt("extras.hudGraphLength"); }
    public int hudUpdateIntervalMs() { return getInt("extras.hudUpdateIntervalMs"); }
    public int hudSampleWindowSize() { return getInt("extras.hudSampleWindowSize"); }
    public boolean hudHideOnF3() { return getBoolean("extras.hudHideOnF3"); }
    public boolean hudHideOnF1() { return getBoolean("extras.hudHideOnF1"); }
    public String hudDisplayMetrics() { return getString("extras.hudDisplayMetrics"); }
    public String hudTextGravity() { return getString("extras.hudTextGravity"); }
    public int hudTextMargin() { return getInt("extras.hudTextMargin"); }
    public boolean hudTextShadowBox() { return getBoolean("extras.hudTextShadowBox"); }
    public boolean hudShowMemory() { return getBoolean("extras.hudShowMemory"); }
    public boolean hudShowGpu() { return getBoolean("extras.hudShowGpu"); }
    public boolean hudShowProfile() { return getBoolean("extras.hudShowProfile"); }
    public boolean hudUse15SecondWindow() { return getBoolean("extras.hudUse15SecondWindow"); }
    public int hudRollingWindowSeconds() { return getInt("extras.hudRollingWindowSeconds"); }

    // Window, Fog, Clouds, Font & Language Extras
    public String fullscreenMode() { return getString("extras.fullscreenMode"); }
    public String borderlessAttachModeF11() { return getString("extras.borderlessAttachModeF11"); }
    public boolean fogEnabled() { return getBoolean("extras.fogEnabled"); }
    public boolean overworldFogEnabled() { return getBoolean("extras.overworldFogEnabled"); }
    public boolean netherFogEnabled() { return getBoolean("extras.netherFogEnabled"); }
    public boolean endFogEnabled() { return getBoolean("extras.endFogEnabled"); }
    public int cloudHeight() { return getInt("extras.cloudHeight"); }
    public boolean fontShadowsEnabled() { return getBoolean("extras.fontShadowsEnabled"); }
    public boolean fastLanguageReload() { return getBoolean("extras.fastLanguageReload"); }

    // True Darkness
    public String darknessMode() { return getString("darkness.mode"); }
    public boolean darknessEnableOnOverworld() { return getBoolean("darkness.enableOnOverworld"); }
    public boolean darknessEnableOnNether() { return getBoolean("darkness.enableOnNether"); }
    public int darknessNetherFogBrightness() { return getInt("darkness.netherFogBrightness"); }
    public boolean darknessEnableOnEnd() { return getBoolean("darkness.enableOnEnd"); }
    public int darknessEndFogBrightness() { return getInt("darkness.endFogBrightness"); }
    public boolean darknessEnableOnSkyless() { return getBoolean("darkness.enableOnSkyless"); }
    public boolean darknessEnableInOtherDimensions() { return getBoolean("darkness.enableInOtherDimensions"); }
    public List<String> darknessDimensionWhitelist() { return getStringList("darkness.dimensionWhitelist"); }
    public boolean darknessBlockLightOnly() { return getBoolean("darkness.blockLightOnly"); }
    public boolean darknessUseMoonPhases() { return getBoolean("darkness.useMoonPhases"); }
    public int darknessNewMoonBrightness() { return getInt("darkness.newMoonBrightness"); }
    public int darknessFullMoonBrightness() { return getInt("darkness.fullMoonBrightness"); }

    // Entity & Block Entity Distance Culling
    public boolean useMaxEntityDistance() { return getBoolean("culling.useMaxEntityDistance"); }
    public int entityMaxDistanceHorizontal() { return getInt("culling.entityMaxDistanceHorizontal"); }
    public int entityMaxDistanceVertical() { return getInt("culling.entityMaxDistanceVertical"); }
    public boolean useMaxBlockEntityDistance() { return getBoolean("culling.useMaxBlockEntityDistance"); }
    public int blockEntityMaxDistanceHorizontal() { return getInt("culling.blockEntityMaxDistanceHorizontal"); }
    public int blockEntityMaxDistanceVertical() { return getInt("culling.blockEntityMaxDistanceVertical"); }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CompiliumConfigSnapshot other)) return false;
        return schemaVersion == other.schemaVersion
                && revision == other.revision
                && values.equals(other.values)
                && unknownFields.equals(other.unknownFields);
    }

    @Override
    public int hashCode() {
        return Objects.hash(schemaVersion, revision, values, unknownFields);
    }
}
