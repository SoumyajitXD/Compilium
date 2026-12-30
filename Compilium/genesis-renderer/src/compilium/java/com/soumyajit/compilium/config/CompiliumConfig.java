package com.soumyajit.compilium.config;

import net.minecraftforge.common.ForgeConfigSpec;

public final class CompiliumConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    // General & Profile
    public static final ForgeConfigSpec.IntValue CONFIG_VERSION = BUILDER
            .comment("Configuration schema marker; 0 means migration has not been verified.")
            .defineInRange("general.configVersion", 0, 0, 10);
    public static final ForgeConfigSpec.BooleanValue DEVELOPMENT_DIAGNOSTICS = BUILDER
            .comment("Enables experimental frame-cadence observation and prediction; does not change graphics settings or write data.")
            .define("general.developmentDiagnostics", false);
    public static final ForgeConfigSpec.ConfigValue<String> PERFORMANCE_PROFILE = BUILDER
            .comment("Active behavioral profile: CONSERVATIVE, BALANCED, PERFORMANCE, AGGRESSIVE, or CUSTOM.")
            .define("general.profile", "BALANCED");
    public static final ForgeConfigSpec.IntValue TARGET_FPS = BUILDER
            .comment("Experimental controller target, in frames per second.")
            .defineInRange("adaptive.targetFps", 60, 20, 240);
    public static final ForgeConfigSpec.BooleanValue OVERLAY_ENABLED = BUILDER
            .comment("Show the experimental diagnostics overlay; frame diagnostics must also be enabled.")
            .define("general.overlay", false);

    // Core Quality-Preserving Optimizations
    public static final ForgeConfigSpec.BooleanValue SKIP_EMPTY_PARTICLE_BUCKETS = BUILDER
            .comment("Quality-preserving: skip empty verified vanilla particle render-type buckets before shader/texture setup.")
            .define("optimization.skipEmptyParticleBuckets", true);
    public static final ForgeConfigSpec.BooleanValue PARTICLE_PROVIDER_CACHE = BUILDER
            .comment("Quality-preserving: cache ParticleType->ParticleProvider lookups to bypass double registry+map hashing on particle creation.")
            .define("optimization.particleProviderCache", true);
    public static final ForgeConfigSpec.BooleanValue ENTITY_CULLING_NO_ALLOC = BUILDER
            .comment("Quality-preserving: eliminate per-entity AABB.inflate(0.5) heap allocations during vanilla frustum culling.")
            .define("optimization.entityCullingNoAlloc", true);
    public static final ForgeConfigSpec.BooleanValue BLOCK_ENTITY_DISTANCE_NO_ALLOC = BUILDER
            .comment("Quality-preserving: eliminate per-block-entity Vec3.atCenterOf allocation in BlockEntityRenderer.shouldRender.")
            .define("optimization.blockEntityDistanceNoAlloc", true);
    public static final ForgeConfigSpec.BooleanValue FONT_WIDTH_CACHE = BUILDER
            .comment("Quality-preserving: bounded, render-thread-confined cache for Font.width(String) measurements (invalidated on resource/font reload).")
            .define("optimization.fontWidthCache", true);
    public static final ForgeConfigSpec.BooleanValue STRING_SPLITTER_WIDTH_NO_ALLOC = BUILDER
            .comment("Quality-preserving: eliminate MutableFloat and lambda allocations in StringSplitter.stringWidth.")
            .define("optimization.stringSplitterWidthNoAlloc", true);
    public static final ForgeConfigSpec.BooleanValue STRING_SPLITTER_EXTENDED_NO_ALLOC = BUILDER
            .comment("Quality-preserving: eliminate MutableFloat/MutableInt/MutableObject allocations in StringSplitter.plainTailByWidth and componentStyleAtWidth.")
            .define("optimization.stringSplitterExtendedNoAlloc", true);
    public static final ForgeConfigSpec.BooleanValue ENTITY_NAME_TAG_NO_ALLOC = BUILDER
            .comment("Quality-preserving: avoid Component.getString() StringBuilder allocation for EntityRenderer.renderNameTag.")
            .define("optimization.entityNameTagNoAlloc", true);

    // Adaptive Controller & Permissions
    public static final ForgeConfigSpec.BooleanValue CAML_ENABLED = BUILDER
            .comment("Master toggle for Compilium Adaptive Machine Learning (CAML) client prediction.")
            .define("adaptive.camlEnabled", true);
    public static final ForgeConfigSpec.BooleanValue ADAPTIVE_ENABLED = BUILDER
            .comment("Experimental adaptive controller. Requires frame diagnostics and explicit action permissions.")
            .define("adaptive.enabled", false);
    public static final ForgeConfigSpec.BooleanValue PERSIST_LEARNING = BUILDER
            .comment("Allow local storage of anonymous adaptive learning state.")
            .define("adaptive.persistLearning", false);
    public static final ForgeConfigSpec.BooleanValue ALLOW_EXPLORATION = BUILDER
            .comment("Allow bounded UCB exploration in CAIE contextual learning.")
            .define("adaptive.allowExploration", true);
    public static final ForgeConfigSpec.DoubleValue MAX_QUALITY_BUDGET_OVERRIDE = BUILDER
            .comment("Override cumulative quality budget (-1.0 uses active profile default).")
            .defineInRange("adaptive.maxQualityBudgetOverride", -1.0, -1.0, 2.0);
    public static final ForgeConfigSpec.DoubleValue TAIL_LATENCY_WEIGHT_OVERRIDE = BUILDER
            .comment("Override tail-latency reward weight (-1.0 uses active profile default).")
            .defineInRange("adaptive.tailLatencyWeightOverride", -1.0, -1.0, 2.0);
    public static final ForgeConfigSpec.BooleanValue ALLOW_DIAGNOSTIC_THROTTLING = BUILDER
            .comment("Allow adaptive reduction of Compilium's prediction update frequency.")
            .define("adaptive.allowDiagnosticThrottling", false);
    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_PARTICLES = BUILDER
            .comment("Explicitly authorize temporary reductions of selected ambient particles by the adaptive controller.")
            .define("adaptive.allowAmbientParticles", false);
    public static final ForgeConfigSpec.IntValue MIN_ADAPTIVE_PARTICLE_BUDGET = BUILDER
            .comment("Lowest ambient particle admissions per tick permitted to the adaptive controller.")
            .defineInRange("adaptive.minimumAmbientParticleBudget", 64, 0, 4096);

    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_ENTITY_DISTANCE = BUILDER
            .comment("Explicitly authorize temporary entity render-distance scaling (never saved to options.txt).")
            .define("adaptive.allowEntityDistance", false);
    public static final ForgeConfigSpec.DoubleValue MIN_ADAPTIVE_ENTITY_DISTANCE = BUILDER
            .comment("Lowest temporary entity distance scale permitted to the adaptive controller.")
            .defineInRange("adaptive.minimumEntityDistance", 0.50, 0.25, 1.00);

    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_CLOUD_DISTANCE = BUILDER
            .comment("Explicitly authorize temporary Embeddium cloud render-distance reductions.")
            .define("adaptive.allowCloudDistance", false);
    public static final ForgeConfigSpec.IntValue MIN_ADAPTIVE_CLOUD_CHUNKS = BUILDER
            .comment("Lowest temporary cloud render distance (chunks) permitted to the adaptive controller.")
            .defineInRange("adaptive.minimumCloudChunks", 2, 1, 32);

    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_SECTION_DISTANCE = BUILDER
            .comment("Explicitly authorize temporary Embeddium chunk-section render distance trimming (does not alter simulation distance).")
            .define("adaptive.allowSectionDistance", false);
    public static final ForgeConfigSpec.DoubleValue MIN_ADAPTIVE_SECTION_SCALE = BUILDER
            .comment("Lowest temporary chunk-section distance factor permitted to the adaptive controller.")
            .defineInRange("adaptive.minimumSectionScale", 0.70, 0.50, 1.00);

    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_ENTITY_SHADOWS = BUILDER
            .comment("Explicitly authorize temporary disabling of vanilla entity ground shadows under high entity load.")
            .define("adaptive.allowEntityShadows", false);

    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_BLOCK_ENTITY_DISTANCE = BUILDER
            .comment("Explicitly authorize temporary block-entity view distance scaling under high block-entity load.")
            .define("adaptive.allowBlockEntityDistance", false);
    public static final ForgeConfigSpec.DoubleValue MIN_ADAPTIVE_BLOCK_ENTITY_SCALE = BUILDER
            .comment("Lowest temporary block-entity view distance scale permitted to the adaptive controller.")
            .defineInRange("adaptive.minimumBlockEntityScale", 0.55, 0.25, 1.00);

    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_TEXTURE_ANIMATIONS = BUILDER
            .comment("Explicitly authorize temporary throttling of animated texture atlas frame uploads.")
            .define("adaptive.allowTextureAnimations", false);
    public static final ForgeConfigSpec.IntValue MAX_ADAPTIVE_TEXTURE_INTERVAL = BUILDER
            .comment("Highest texture animation tick interval (1=normal, 2=half-rate, 4=quarter-rate) permitted.")
            .defineInRange("adaptive.maxTextureAnimationInterval", 4, 1, 8);

    public static final ForgeConfigSpec.BooleanValue ALLOW_ADAPTIVE_AMBIENT_TICKS = BUILDER
            .comment("Explicitly authorize temporary reduction of client-side cosmetic ambient block particle ticks.")
            .define("adaptive.allowAmbientTicks", false);
    public static final ForgeConfigSpec.DoubleValue MIN_ADAPTIVE_AMBIENT_TICK_SCALE = BUILDER
            .comment("Lowest client ambient tick iteration scale permitted to the adaptive controller.")
            .defineInRange("adaptive.minimumAmbientTickScale", 0.35, 0.25, 1.00);

    // Manual Rendering Trade-Offs
    public static final ForgeConfigSpec.DoubleValue ENTITY_RENDER_SCALE = BUILDER
            .comment("Visual trade-off: cap vanilla entity view scale, including players and modded entities (1.0 means unchanged).")
            .defineInRange("rendering.entityScale", 1.0, 0.25, 1.0);
    public static final ForgeConfigSpec.DoubleValue HOSTILE_ENTITY_RENDER_SCALE = BUILDER
            .comment("Visual trade-off: separate distance multiplier for hostile entities (1.0 means unchanged).")
            .defineInRange("rendering.hostileEntityScale", 1.0, 0.25, 1.0);
    public static final ForgeConfigSpec.DoubleValue PASSIVE_ENTITY_RENDER_SCALE = BUILDER
            .comment("Visual trade-off: distance multiplier for passive/animal entities (1.0 means unchanged).")
            .defineInRange("rendering.passiveEntityScale", 1.0, 0.25, 1.0);
    public static final ForgeConfigSpec.DoubleValue AMBIENT_ENTITY_RENDER_SCALE = BUILDER
            .comment("Visual trade-off: distance multiplier for ambient entities (1.0 means unchanged).")
            .defineInRange("rendering.ambientEntityScale", 1.0, 0.25, 1.0);
    public static final ForgeConfigSpec.DoubleValue PROJECTILE_ENTITY_RENDER_SCALE = BUILDER
            .comment("Visual trade-off: distance multiplier for projectile entities (1.0 means unchanged).")
            .defineInRange("rendering.projectileEntityScale", 1.0, 0.25, 1.0);
    public static final ForgeConfigSpec.DoubleValue ITEM_ENTITY_RENDER_SCALE = BUILDER
            .comment("Visual trade-off: distance multiplier for dropped items and XP orbs (1.0 means unchanged).")
            .defineInRange("rendering.itemEntityScale", 1.0, 0.25, 1.0);
    public static final ForgeConfigSpec.DoubleValue MISC_ENTITY_RENDER_SCALE = BUILDER
            .comment("Visual trade-off: distance multiplier for miscellaneous entities (1.0 means unchanged).")
            .defineInRange("rendering.miscEntityScale", 1.0, 0.25, 1.0);
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> ENTITY_DISTANCE_EXEMPTIONS = BUILDER
            .comment("Entity type IDs (namespace:path) or namespaces (namespace:*) exempt from category distance scaling.")
            .defineListAllowEmpty(java.util.List.of("rendering", "entityDistanceExemptions"), java.util.List::of,
                    value -> value instanceof String s && s.matches("[a-z0-9_.-]+:(\\*|[a-z0-9_./-]+)"));
    public static final ForgeConfigSpec.IntValue BLOCK_ENTITY_RENDER_CAP = BUILDER
            .comment("Visual trade-off: maximum block-entity rendering distance in blocks for renderers using vanilla's default distance check; 0 disables the cap. Custom renderer checks are preserved.")
            .defineInRange("rendering.blockEntityDistanceCap", 0, 0, 256);
    public static final ForgeConfigSpec.BooleanValue COSMETIC_PARTICLE_LIMIT = BUILDER
            .comment("Experimental visual-quality trade-off: limit selected ambient biome particles.")
            .define("rendering.limitCosmeticParticles", false);
    public static final ForgeConfigSpec.IntValue COSMETIC_PARTICLE_BUDGET = BUILDER
            .comment("Maximum selected ambient particles admitted per game tick when the limit is enabled.")
            .defineInRange("rendering.cosmeticParticleBudget", 128, 0, 4096);

    // Locks protect the corresponding effective value from adaptive changes.
    // Missing entries in older configurations default to false.
    public static final ForgeConfigSpec.BooleanValue PROTECT_PARTICLE_BUDGET = BUILDER.comment("Prevent adaptive changes to the particle budget.").define("protected.particleBudget", false);
    public static final ForgeConfigSpec.BooleanValue PROTECT_ENTITY_DISTANCE = BUILDER.comment("Prevent adaptive changes to entity distance.").define("protected.entityDistance", false);
    public static final ForgeConfigSpec.BooleanValue PROTECT_CLOUD_DISTANCE = BUILDER.comment("Prevent adaptive changes to cloud distance.").define("protected.cloudDistance", false);
    public static final ForgeConfigSpec.BooleanValue PROTECT_SECTION_DISTANCE = BUILDER.comment("Prevent adaptive changes to section distance.").define("protected.sectionDistance", false);
    public static final ForgeConfigSpec.BooleanValue PROTECT_ENTITY_SHADOWS = BUILDER.comment("Prevent adaptive changes to entity shadows.").define("protected.entityShadows", false);
    public static final ForgeConfigSpec.BooleanValue PROTECT_BLOCK_ENTITY_DISTANCE = BUILDER.comment("Prevent adaptive changes to block entity distance.").define("protected.blockEntityDistance", false);
    public static final ForgeConfigSpec.BooleanValue PROTECT_TEXTURE_ANIMATIONS = BUILDER.comment("Prevent adaptive changes to texture animation timing.").define("protected.textureAnimations", false);
    public static final ForgeConfigSpec.BooleanValue PROTECT_AMBIENT_TICKS = BUILDER.comment("Prevent adaptive changes to ambient ticks.").define("protected.ambientTicks", false);

    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> BLOCK_ENTITY_DISTANCE_EXEMPTIONS = BUILDER
            .comment("Block entity IDs (namespace:path) or namespaces (namespace:*) exempt from the distance cap.")
            .defineListAllowEmpty(java.util.List.of("rendering", "blockEntityDistanceExemptions"), java.util.List::of,
                    value -> value instanceof String s && s.matches("[a-z0-9_.-]+:(\\*|[a-z0-9_./-]+)"));
    public static final ForgeConfigSpec SPEC = BUILDER.build();

    private CompiliumConfig() { }
}
