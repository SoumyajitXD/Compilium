package com.soumyajit.compilium.config;

import com.soumyajit.compilium.diagnostics.PerformanceHudConfig;
import com.soumyajit.compilium.extras.DisplayOptions;
import com.soumyajit.compilium.extras.TrueDarknessEngine;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Authoritative schema, defaults, bounds, categories, apply policies, and
 * cross-setting validation for all Compilium-owned configuration settings.
 */
public final class CompiliumConfigSchema {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final int MAX_EXEMPTION_ENTRIES = 1024;
    private static final Pattern EXEMPTION_PATTERN = Pattern.compile("[a-z0-9_.-]+:(\\*|[a-z0-9_./-]+)");

    public enum ValueType {
        BOOLEAN, INT, DOUBLE, STRING, STRING_LIST
    }

    public enum Category {
        GENERAL("general"),
        QUALITY("quality"),
        PERFORMANCE("performance"),
        ADAPTIVE("adaptive"),
        DARKNESS("darkness"),
        CULLING("culling"),
        EXTRAS("extras"),
        DIAGNOSTICS("diagnostics");

        private final String id;

        Category(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    public enum ApplyPolicy {
        LIVE,
        RESOURCE_RELOAD,
        RENDERER_RELOAD,
        RESTART_REQUIRED
    }

    public record SettingDefinition(
            String key,
            ValueType type,
            Object defaultValue,
            double minValue,
            double maxValue,
            Category category,
            ApplyPolicy applyPolicy,
            String description
    ) {
        public SettingDefinition {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(defaultValue, "defaultValue");
            Objects.requireNonNull(category, "category");
            Objects.requireNonNull(applyPolicy, "applyPolicy");
            Objects.requireNonNull(description, "description");
        }
    }

    public static final class ValidationException extends IllegalArgumentException {
        private final List<String> errors;

        public ValidationException(List<String> errors) {
            super(errors.isEmpty() ? "Invalid configuration" : String.join("; ", errors));
            this.errors = List.copyOf(errors);
        }

        public List<String> errors() {
            return errors;
        }
    }

    private static final Map<String, SettingDefinition> DEFINITIONS;

    static {
        Map<String, SettingDefinition> map = new LinkedHashMap<>();

        // General
        reg(map, "general.configVersion", ValueType.INT, CURRENT_SCHEMA_VERSION, 0, 10, Category.GENERAL, ApplyPolicy.RESTART_REQUIRED,
                "Configuration schema version.");
        reg(map, "general.profile", ValueType.STRING, "BALANCED", 0, 0, Category.GENERAL, ApplyPolicy.LIVE,
                "Active behavioral profile: CONSERVATIVE, BALANCED, PERFORMANCE, AGGRESSIVE, or CUSTOM.");
        reg(map, "adaptive.targetFps", ValueType.INT, 60, 20, 240, Category.GENERAL, ApplyPolicy.LIVE,
                "Target frame rate for the adaptive controller.");

        // Performance (quality-preserving optimizations)
        reg(map, "optimization.skipEmptyParticleBuckets", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Skip empty verified vanilla particle render-type buckets before shader/texture setup.");
        reg(map, "optimization.particleProviderCache", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Cache ParticleType->ParticleProvider lookups.");
        reg(map, "optimization.entityCullingNoAlloc", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Eliminate per-entity AABB.inflate(0.5) heap allocations during frustum culling.");
        reg(map, "optimization.blockEntityDistanceNoAlloc", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Eliminate per-block-entity Vec3.atCenterOf allocation in distance checks.");
        reg(map, "optimization.fontWidthCache", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Bounded, render-thread-confined cache for Font.width(String) measurements.");
        reg(map, "optimization.stringSplitterWidthNoAlloc", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Eliminate MutableFloat and lambda allocations in StringSplitter.stringWidth.");
        reg(map, "optimization.stringSplitterExtendedNoAlloc", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Eliminate allocations in StringSplitter.plainTailByWidth and componentStyleAtWidth.");
        reg(map, "optimization.entityNameTagNoAlloc", ValueType.BOOLEAN, false, 0, 0, Category.PERFORMANCE, ApplyPolicy.LIVE,
                "Avoid Component.getString() StringBuilder allocation for EntityRenderer.renderNameTag.");

        // Quality (manual rendering trade-offs and exemptions)
        reg(map, "rendering.entityScale", ValueType.DOUBLE, 1.0, 0.25, 1.0, Category.QUALITY, ApplyPolicy.LIVE,
                "Cap vanilla entity view scale (1.0 means unchanged).");
        reg(map, "rendering.hostileEntityScale", ValueType.DOUBLE, 1.0, 0.25, 1.0, Category.QUALITY, ApplyPolicy.LIVE,
                "Separate distance multiplier for hostile entities.");
        reg(map, "rendering.passiveEntityScale", ValueType.DOUBLE, 1.0, 0.25, 1.0, Category.QUALITY, ApplyPolicy.LIVE,
                "Distance multiplier for passive/animal entities.");
        reg(map, "rendering.ambientEntityScale", ValueType.DOUBLE, 1.0, 0.25, 1.0, Category.QUALITY, ApplyPolicy.LIVE,
                "Distance multiplier for ambient entities.");
        reg(map, "rendering.projectileEntityScale", ValueType.DOUBLE, 1.0, 0.25, 1.0, Category.QUALITY, ApplyPolicy.LIVE,
                "Distance multiplier for projectile entities.");
        reg(map, "rendering.itemEntityScale", ValueType.DOUBLE, 1.0, 0.25, 1.0, Category.QUALITY, ApplyPolicy.LIVE,
                "Distance multiplier for dropped items and XP orbs.");
        reg(map, "rendering.miscEntityScale", ValueType.DOUBLE, 1.0, 0.25, 1.0, Category.QUALITY, ApplyPolicy.LIVE,
                "Distance multiplier for miscellaneous entities.");
        reg(map, "rendering.entityDistanceExemptions", ValueType.STRING_LIST, List.<String>of(), 0, 0, Category.QUALITY, ApplyPolicy.LIVE,
                "Entity type IDs (namespace:path) or namespaces (namespace:*) exempt from distance scaling.");
        reg(map, "rendering.blockEntityDistanceCap", ValueType.INT, 0, 0, 256, Category.QUALITY, ApplyPolicy.LIVE,
                "Maximum block-entity rendering distance in blocks (0 disables).");
        reg(map, "rendering.blockEntityDistanceExemptions", ValueType.STRING_LIST, List.<String>of(), 0, 0, Category.QUALITY, ApplyPolicy.LIVE,
                "Block entity IDs (namespace:path) or namespaces (namespace:*) exempt from distance cap.");
        reg(map, "rendering.limitCosmeticParticles", ValueType.BOOLEAN, false, 0, 0, Category.QUALITY, ApplyPolicy.LIVE,
                "Limit selected ambient biome particles.");
        reg(map, "rendering.cosmeticParticleBudget", ValueType.INT, 128, 0, 4096, Category.QUALITY, ApplyPolicy.LIVE,
                "Maximum selected ambient particles admitted per game tick.");

        // Adaptive Engine (controller, permissions, overrides, locks)
        reg(map, "adaptive.enabled", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Enable experimental adaptive controller (requires frame diagnostics and permissions).");
        reg(map, "adaptive.persistLearning", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Allow local storage of anonymous adaptive learning state.");
        reg(map, "adaptive.allowExploration", ValueType.BOOLEAN, true, 0, 0, Category.ADAPTIVE, ApplyPolicy.RESTART_REQUIRED,
                "Allow bounded UCB exploration in CAIE contextual learning (restart required).");
        reg(map, "adaptive.maxQualityBudgetOverride", ValueType.DOUBLE, -1.0, -1.0, 2.0, Category.ADAPTIVE, ApplyPolicy.RESTART_REQUIRED,
                "Override cumulative quality budget (-1.0 uses active profile default; restart required).");
        reg(map, "adaptive.tailLatencyWeightOverride", ValueType.DOUBLE, -1.0, -1.0, 2.0, Category.ADAPTIVE, ApplyPolicy.RESTART_REQUIRED,
                "Override tail-latency reward weight (-1.0 uses active profile default; restart required).");
        reg(map, "adaptive.allowDiagnosticThrottling", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Allow adaptive reduction of Compilium's prediction update frequency.");
        reg(map, "adaptive.allowAmbientParticles", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary reductions of selected ambient particles.");
        reg(map, "adaptive.minimumAmbientParticleBudget", ValueType.INT, 64, 0, 4096, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Lowest ambient particle admissions per tick permitted to adaptive controller.");
        reg(map, "adaptive.allowEntityDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary entity render-distance scaling.");
        reg(map, "adaptive.minimumEntityDistance", ValueType.DOUBLE, 0.50, 0.25, 1.00, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Lowest temporary entity distance scale permitted.");
        reg(map, "adaptive.allowCloudDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary Embeddium cloud render-distance reductions.");
        reg(map, "adaptive.minimumCloudChunks", ValueType.INT, 2, 1, 32, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Lowest temporary cloud render distance (chunks) permitted.");
        reg(map, "adaptive.allowSectionDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary Embeddium chunk-section render distance trimming.");
        reg(map, "adaptive.minimumSectionScale", ValueType.DOUBLE, 0.70, 0.50, 1.00, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Lowest temporary chunk-section distance factor permitted.");
        reg(map, "adaptive.allowEntityShadows", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary disabling of vanilla entity ground shadows.");
        reg(map, "adaptive.allowBlockEntityDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary block-entity view distance scaling.");
        reg(map, "adaptive.minimumBlockEntityScale", ValueType.DOUBLE, 0.55, 0.25, 1.00, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Lowest temporary block-entity view distance scale permitted.");
        reg(map, "adaptive.allowTextureAnimations", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary throttling of animated texture atlas frame uploads.");
        reg(map, "adaptive.maxTextureAnimationInterval", ValueType.INT, 4, 1, 8, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Highest texture animation tick interval permitted.");
        reg(map, "adaptive.allowAmbientTicks", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Authorize temporary reduction of client-side cosmetic ambient block particle ticks.");
        reg(map, "adaptive.minimumAmbientTickScale", ValueType.DOUBLE, 0.35, 0.25, 1.00, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Lowest client ambient tick iteration scale permitted.");

        // Locks (protect effective values from adaptive changes)
        reg(map, "protected.particleBudget", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to the particle budget.");
        reg(map, "protected.entityDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to entity distance.");
        reg(map, "protected.cloudDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to cloud distance.");
        reg(map, "protected.sectionDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to section distance.");
        reg(map, "protected.entityShadows", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to entity shadows.");
        reg(map, "protected.blockEntityDistance", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to block entity distance.");
        reg(map, "protected.textureAnimations", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to texture animation timing.");
        reg(map, "protected.ambientTicks", ValueType.BOOLEAN, false, 0, 0, Category.ADAPTIVE, ApplyPolicy.LIVE,
                "Prevent adaptive changes to ambient ticks.");

        // Extras (connected to real implementations, preserving visual behavior by default)
        reg(map, "extras.weatherParticlesEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow weather/ambient rain and splash particles.");
        reg(map, "extras.entityShadowsEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow vanilla entity ground shadows.");
        reg(map, "extras.textureAnimationsEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow animated texture atlas frame uploads (disable to freeze animations).");
        reg(map, "extras.ambientParticlesEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow client-side ambient block particle ticks.");
        reg(map, "extras.smokeParticlesEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow smoke and campfire smoke particles.");
        reg(map, "extras.explosionParticlesEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow explosion and poof particles.");
        reg(map, "extras.potionParticlesEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow potion, spell, and entity effect particles.");
        reg(map, "extras.fireworkParticlesEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow firework spark and flash particles.");
        reg(map, "extras.portalParticlesEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Allow nether/reverse portal particles.");
        reg(map, "extras.particleDistanceCap", ValueType.INT, 0, 0, 128, Category.EXTRAS, ApplyPolicy.LIVE,
                "Maximum particle spawn distance in blocks (0 means unlimited).");
        reg(map, "extras.cloudDistanceChunks", ValueType.INT, 0, 0, 32, Category.EXTRAS, ApplyPolicy.LIVE,
                "Manual cloud render distance cap in chunks via Embeddium API (0 uses default).");
        reg(map, "extras.zoomEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Enable configurable Compilium camera zoom keybind.");
        reg(map, "extras.zoomFactor", ValueType.DOUBLE, 4.0, 1.5, 12.0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Camera zoom magnification divisor (1.5x to 12.0x).");
        reg(map, "extras.showCoordinates", ValueType.BOOLEAN, false, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Display compact player XYZ coordinates on screen.");
        reg(map, "extras.showClock", ValueType.BOOLEAN, false, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Display compact in-game day and time clock on screen.");
        reg(map, "extras.fpsOverlayEnabled", ValueType.BOOLEAN, false, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Enable the Compilium Performance HUD overlay.");
        reg(map, "extras.hudMode", ValueType.STRING, "DETAILED", 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD display mode: MINIMAL, DETAILED, or ADVANCED.");
        reg(map, "extras.hudPosition", ValueType.STRING, "TOP_LEFT", 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD screen corner: TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, or BOTTOM_RIGHT.");
        reg(map, "extras.hudOffsetX", ValueType.INT, 6, 0, 512, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD horizontal offset in GUI-scaled pixels.");
        reg(map, "extras.hudOffsetY", ValueType.INT, 6, 0, 512, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD vertical offset in GUI-scaled pixels.");
        reg(map, "extras.hudScale", ValueType.DOUBLE, 1.0, 0.50, 2.00, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD text and graph scale multiplier.");
        reg(map, "extras.hudTextColor", ValueType.STRING, "#FFFFFF", 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD base text color in #RRGGBB format.");
        reg(map, "extras.hudDynamicColor", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Colorize primary FPS readout dynamically against target FPS.");
        reg(map, "extras.hudBackgroundVisible", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Render a translucent backdrop behind the Performance HUD.");
        reg(map, "extras.hudBackgroundOpacity", ValueType.DOUBLE, 0.45, 0.0, 0.95, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD backdrop opacity (0.0 to 0.95).");
        reg(map, "extras.hudTextShadow", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Render drop shadows on Performance HUD text.");
        reg(map, "extras.hudBrandingVisible", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Legacy preference retained for configuration compatibility; the HUD has no branding header.");
        reg(map, "extras.hudShowAverageFps", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show rolling average FPS in Detailed/Advanced modes.");
        reg(map, "extras.hudShowOnePercentLow", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show 1% low FPS in Detailed/Advanced modes.");
        reg(map, "extras.hudShowPointOnePercentLow", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show 0.1% low FPS in Advanced mode when sufficient samples exist.");
        reg(map, "extras.hudShowFrameTime", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show frame time in milliseconds in Detailed/Advanced modes.");
        reg(map, "extras.hudShowPercentiles", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show P95 and P99 frame-time percentiles in Advanced mode.");
        reg(map, "extras.hudShowAdaptiveStatus", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show adaptive engine status in Advanced mode.");
        reg(map, "extras.hudShowOptimizations", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show active Compilium optimization count in Advanced mode.");
        reg(map, "extras.hudGraphVisible", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show frame-time history graph in Detailed/Advanced modes.");
        reg(map, "extras.hudGraphLength", ValueType.INT, 90, 30, 240, Category.EXTRAS, ApplyPolicy.LIVE,
                "Number of recent frames displayed in the frame-time graph.");
        reg(map, "extras.hudUpdateIntervalMs", ValueType.INT, 500, 50, 2000, Category.EXTRAS, ApplyPolicy.LIVE,
                "Performance HUD refresh interval in milliseconds. Saved values below 500 use a 500 ms minimum.");
        reg(map, "extras.hudSampleWindowSize", ValueType.INT, 240, 60, 1000, Category.EXTRAS, ApplyPolicy.LIVE,
                "Number of recent frame intervals used for rolling HUD statistics.");
        reg(map, "extras.hudHideOnF3", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Hide the Performance HUD while the F3 debug screen is open.");
        reg(map, "extras.hudHideOnF1", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Hide the Performance HUD when the vanilla HUD is hidden with F1.");
        reg(map, "extras.hudDisplayMetrics", ValueType.STRING, "OFF", 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Display extra system metrics on HUD: OFF, ON, GPU, or RAM.");
        reg(map, "extras.hudTextGravity", ValueType.STRING, "LEFT", 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Horizontal alignment of HUD lines: LEFT, CENTER, or RIGHT.");
        reg(map, "extras.hudTextMargin", ValueType.INT, 12, 0, 64, Category.EXTRAS, ApplyPolicy.LIVE,
                "HUD edge margin in GUI-scaled pixels.");
        reg(map, "extras.hudTextShadowBox", ValueType.BOOLEAN, false, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Use an F3-style shadow box backdrop behind HUD text.");
        reg(map, "extras.hudShowMemory", ValueType.BOOLEAN, false, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show Java heap memory usage in Performance HUD.");
        reg(map, "extras.hudShowGpu", ValueType.BOOLEAN, false, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show GPU utilization/frame time when supported (reports unavailable otherwise).");
        reg(map, "extras.hudShowProfile", ValueType.BOOLEAN, false, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Show active Compilium performance profile in Performance HUD.");
        reg(map, "extras.hudUse15SecondWindow", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Use a time-based rolling window for HUD statistics, limited by the bounded sample buffer.");
        reg(map, "extras.hudRollingWindowSeconds", ValueType.INT, 10, 1, 60, Category.EXTRAS, ApplyPolicy.LIVE,
                "Rolling time window duration in seconds when time-based HUD statistics are active.");

        // Window, Fog, Clouds, Font & Language Extras
        reg(map, "extras.fullscreenMode", ValueType.STRING, "WINDOWED", 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Window display mode: WINDOWED, BORDERLESS, or FULLSCREEN.");
        reg(map, "extras.borderlessAttachModeF11", ValueType.STRING, "OFF", 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "F11 fullscreen key behavior: OFF (vanilla), ATTACH, or REPLACE (borderless).");
        reg(map, "extras.fogEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Global terrain fog toggle (yields to active shaders).");
        reg(map, "extras.overworldFogEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Enable terrain fog in the Overworld.");
        reg(map, "extras.netherFogEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Enable terrain fog in the Nether.");
        reg(map, "extras.endFogEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Enable terrain fog in the End.");
        reg(map, "extras.cloudHeight", ValueType.INT, 192, 0, 512, Category.EXTRAS, ApplyPolicy.LIVE,
                "Overworld cloud layer height in blocks (vanilla default: 192).");
        reg(map, "extras.fontShadowsEnabled", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Global Minecraft text drop-shadow toggle.");
        reg(map, "extras.fastLanguageReload", ValueType.BOOLEAN, true, 0, 0, Category.EXTRAS, ApplyPolicy.LIVE,
                "Reload only language tables instead of all resource packs when switching language.");

        // True Darkness
        reg(map, "darkness.mode", ValueType.STRING, "OFF", 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "True Darkness intensity: OFF, DIM, DARK, TOTAL_DARKNESS, or PITCH_BLACK.");
        reg(map, "darkness.enableOnOverworld", ValueType.BOOLEAN, true, 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Enable True Darkness in the Overworld.");
        reg(map, "darkness.enableOnNether", ValueType.BOOLEAN, false, 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Enable True Darkness in the Nether.");
        reg(map, "darkness.netherFogBrightness", ValueType.INT, 50, 0, 100, Category.DARKNESS, ApplyPolicy.LIVE,
                "Nether fog brightness percentage when True Darkness is enabled on the Nether.");
        reg(map, "darkness.enableOnEnd", ValueType.BOOLEAN, false, 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Enable True Darkness in the End.");
        reg(map, "darkness.endFogBrightness", ValueType.INT, 50, 0, 100, Category.DARKNESS, ApplyPolicy.LIVE,
                "End fog brightness percentage when True Darkness is enabled on the End.");
        reg(map, "darkness.enableOnSkyless", ValueType.BOOLEAN, false, 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Enable True Darkness in modded dimensions without skylight.");
        reg(map, "darkness.enableInOtherDimensions", ValueType.BOOLEAN, false, 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Enable True Darkness by default in other modded dimensions.");
        reg(map, "darkness.dimensionWhitelist", ValueType.STRING_LIST, List.<String>of(), 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Dimension IDs (namespace:path) or namespaces (namespace:*) with True Darkness enabled.");
        reg(map, "darkness.blockLightOnly", ValueType.BOOLEAN, false, 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Only apply darkness where block light is zero.");
        reg(map, "darkness.useMoonPhases", ValueType.BOOLEAN, true, 0, 0, Category.DARKNESS, ApplyPolicy.LIVE,
                "Modulate Overworld night darkness using the current moon phase.");
        reg(map, "darkness.newMoonBrightness", ValueType.INT, 0, 0, 100, Category.DARKNESS, ApplyPolicy.LIVE,
                "Minimum night ambient brightness percentage during a new moon.");
        reg(map, "darkness.fullMoonBrightness", ValueType.INT, 25, 0, 100, Category.DARKNESS, ApplyPolicy.LIVE,
                "Maximum night ambient brightness percentage during a full moon.");

        // Entity & Block Entity Distance Culling
        reg(map, "culling.useMaxEntityDistance", ValueType.BOOLEAN, false, 0, 0, Category.CULLING, ApplyPolicy.LIVE,
                "Enable explicit horizontal/vertical maximum entity rendering distance.");
        reg(map, "culling.entityMaxDistanceHorizontal", ValueType.INT, 64, 16, 256, Category.CULLING, ApplyPolicy.LIVE,
                "Maximum horizontal entity rendering distance in blocks.");
        reg(map, "culling.entityMaxDistanceVertical", ValueType.INT, 32, 16, 256, Category.CULLING, ApplyPolicy.LIVE,
                "Maximum vertical entity rendering distance in blocks.");
        reg(map, "culling.useMaxBlockEntityDistance", ValueType.BOOLEAN, false, 0, 0, Category.CULLING, ApplyPolicy.LIVE,
                "Enable explicit horizontal/vertical maximum block-entity rendering distance.");
        reg(map, "culling.blockEntityMaxDistanceHorizontal", ValueType.INT, 64, 16, 256, Category.CULLING, ApplyPolicy.LIVE,
                "Maximum horizontal block-entity rendering distance in blocks.");
        reg(map, "culling.blockEntityMaxDistanceVertical", ValueType.INT, 32, 16, 256, Category.CULLING, ApplyPolicy.LIVE,
                "Maximum vertical block-entity rendering distance in blocks.");

        // Diagnostics
        reg(map, "general.developmentDiagnostics", ValueType.BOOLEAN, false, 0, 0, Category.DIAGNOSTICS, ApplyPolicy.LIVE,
                "Enable frame-cadence observation and prediction.");
        reg(map, "general.overlay", ValueType.BOOLEAN, false, 0, 0, Category.DIAGNOSTICS, ApplyPolicy.LIVE,
                "Show the full experimental diagnostics overlay (requires frame diagnostics).");

        DEFINITIONS = Collections.unmodifiableMap(map);
    }

    private static void reg(
            Map<String, SettingDefinition> map,
            String key,
            ValueType type,
            Object defaultValue,
            double minValue,
            double maxValue,
            Category category,
            ApplyPolicy applyPolicy,
            String description
    ) {
        if (map.putIfAbsent(key, new SettingDefinition(key, type, defaultValue, minValue, maxValue, category, applyPolicy, description)) != null) {
            throw new IllegalStateException("Duplicate setting key: " + key);
        }
    }

    private CompiliumConfigSchema() { }

    public static Collection<SettingDefinition> definitions() {
        return DEFINITIONS.values();
    }

    public static SettingDefinition definition(String key) {
        return DEFINITIONS.get(key);
    }

    public static boolean isKnownKey(String key) {
        return DEFINITIONS.containsKey(key);
    }

    public static Map<String, Object> defaultsMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (SettingDefinition def : DEFINITIONS.values()) {
            out.put(def.key(), def.defaultValue() instanceof List<?> list ? List.copyOf(list) : def.defaultValue());
        }
        return Collections.unmodifiableMap(out);
    }

    public static boolean isValidExemption(String entry) {
        return entry != null && EXEMPTION_PATTERN.matcher(entry).matches();
    }

    /** Validates types, bounds, list syntax, and cross-setting constraints. */
    public static void validate(Map<String, Object> values) {
        Objects.requireNonNull(values, "values");
        List<String> errors = new ArrayList<>();

        for (SettingDefinition def : DEFINITIONS.values()) {
            Object raw = values.get(def.key());
            if (raw == null) {
                errors.add("Missing required setting: " + def.key());
                continue;
            }
            switch (def.type()) {
                case BOOLEAN -> {
                    if (!(raw instanceof Boolean)) {
                        errors.add(def.key() + " must be boolean, got " + raw.getClass().getSimpleName());
                    }
                }
                case INT -> {
                    if (!(raw instanceof Integer i)) {
                        errors.add(def.key() + " must be integer, got " + raw.getClass().getSimpleName());
                    } else if (i < (int) def.minValue() || i > (int) def.maxValue()) {
                        errors.add(def.key() + " out of range [" + (int) def.minValue() + ", " + (int) def.maxValue() + "]: " + i);
                    }
                }
                case DOUBLE -> {
                    if (!(raw instanceof Double d)) {
                        errors.add(def.key() + " must be double, got " + raw.getClass().getSimpleName());
                    } else if (!Double.isFinite(d) || d < def.minValue() || d > def.maxValue()) {
                        errors.add(def.key() + " out of range [" + def.minValue() + ", " + def.maxValue() + "]: " + d);
                    }
                }
                case STRING -> {
                    if (!(raw instanceof String s)) {
                        errors.add(def.key() + " must be string");
                    } else if ("general.profile".equals(def.key())) {
                        boolean validProfile = false;
                        for (PerformanceProfile p : PerformanceProfile.values()) {
                            if (p.name().equalsIgnoreCase(s.trim())) {
                                validProfile = true;
                                break;
                            }
                        }
                        if (!validProfile) {
                            errors.add("general.profile unknown: " + s);
                        }
                    } else if ("extras.hudMode".equals(def.key()) && !PerformanceHudConfig.Mode.isValid(s)) {
                        errors.add("extras.hudMode unknown: " + s);
                    } else if ("extras.hudPosition".equals(def.key()) && !PerformanceHudConfig.Position.isValid(s)) {
                        errors.add("extras.hudPosition unknown: " + s);
                    } else if ("extras.hudTextColor".equals(def.key()) && !PerformanceHudConfig.isValidHexColor(s)) {
                        errors.add("extras.hudTextColor must be #RRGGBB, got: " + s);
                    } else if ("extras.hudDisplayMetrics".equals(def.key()) && !DisplayOptions.HudDisplayMetrics.isValid(s)) {
                        errors.add("extras.hudDisplayMetrics unknown: " + s);
                    } else if ("extras.hudTextGravity".equals(def.key()) && !DisplayOptions.HudTextGravity.isValid(s)) {
                        errors.add("extras.hudTextGravity unknown: " + s);
                    } else if ("extras.fullscreenMode".equals(def.key()) && !DisplayOptions.FullscreenMode.isValid(s)) {
                        errors.add("extras.fullscreenMode unknown: " + s);
                    } else if ("extras.borderlessAttachModeF11".equals(def.key()) && !DisplayOptions.BorderlessAttachMode.isValid(s)) {
                        errors.add("extras.borderlessAttachModeF11 unknown: " + s);
                    } else if ("darkness.mode".equals(def.key()) && !TrueDarknessEngine.Mode.isValid(s)) {
                        errors.add("darkness.mode unknown: " + s);
                    }
                }
                case STRING_LIST -> {
                    if (!(raw instanceof List<?> list)) {
                        errors.add(def.key() + " must be string list");
                    } else {
                        if (list.size() > MAX_EXEMPTION_ENTRIES) {
                            errors.add(def.key() + " exceeds maximum size " + MAX_EXEMPTION_ENTRIES);
                        }
                        Set<String> seen = new LinkedHashSet<>();
                        for (Object item : list) {
                            if (!(item instanceof String s) || !isValidExemption(s)) {
                                errors.add(def.key() + " contains invalid exemption entry: " + item);
                            } else if (!seen.add(s)) {
                                errors.add(def.key() + " contains duplicate exemption entry: " + s);
                            }
                        }
                    }
                }
            }
        }

        // Cross-setting constraints
        Object targetObj = values.get("adaptive.targetFps");
        Object profileObj = values.get("general.profile");
        if (profileObj instanceof String profileStr && targetObj instanceof Integer targetFps) {
            String upper = profileStr.trim().toUpperCase(Locale.ROOT);
            if (!"CUSTOM".equals(upper)) {
                try {
                    PerformanceProfile p = PerformanceProfile.valueOf(upper);
                    if (p.targetFps() > 0 && p.targetFps() != targetFps) {
                        errors.add("Preset profile " + p.name() + " requires adaptive.targetFps=" + p.targetFps() + " (or use CUSTOM)");
                    }
                } catch (IllegalArgumentException ignored) {
                    // Already reported above
                }
            }
        }

        Object adaptiveParticleMin = values.get("adaptive.minimumAmbientParticleBudget");
        Object manualParticleBudget = values.get("rendering.cosmeticParticleBudget");
        Object manualParticleLimit = values.get("rendering.limitCosmeticParticles");
        if (Boolean.TRUE.equals(manualParticleLimit)
                && adaptiveParticleMin instanceof Integer minP
                && manualParticleBudget instanceof Integer maxP
                && minP > maxP) {
            errors.add("adaptive.minimumAmbientParticleBudget (" + minP + ") cannot exceed rendering.cosmeticParticleBudget (" + maxP + ") when limitCosmeticParticles is enabled");
        }

        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }

    public static Object parseValue(SettingDefinition def, String encoded) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(encoded, "encoded");
        return switch (def.type()) {
            case BOOLEAN -> {
                if ("true".equalsIgnoreCase(encoded)) yield Boolean.TRUE;
                if ("false".equalsIgnoreCase(encoded)) yield Boolean.FALSE;
                throw new IllegalArgumentException("Invalid boolean for " + def.key() + ": " + encoded);
            }
            case INT -> {
                try {
                    yield Integer.parseInt(encoded.trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Invalid int for " + def.key() + ": " + encoded, ex);
                }
            }
            case DOUBLE -> {
                try {
                    yield Double.parseDouble(encoded.trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Invalid double for " + def.key() + ": " + encoded, ex);
                }
            }
            case STRING -> encoded;
            case STRING_LIST -> decodeList(encoded);
        };
    }

    public static String encodeValue(SettingDefinition def, Object value) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(value, "value");
        return switch (def.type()) {
            case BOOLEAN, INT, DOUBLE -> String.valueOf(value);
            case STRING -> ((String) value);
            case STRING_LIST -> {
                @SuppressWarnings("unchecked")
                List<String> list = (List<String>) value;
                yield encodeList(list);
            }
        };
    }

    private static String encodeList(List<String> list) {
        if (list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static List<String> decodeList(String encoded) {
        if (encoded.isEmpty()) return List.of();
        String[] parts = encoded.split("\\n", -1);
        List<String> out = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (!part.isEmpty()) out.add(part);
        }
        return List.copyOf(out);
    }
}
