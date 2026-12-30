package com.soumyajit.compilium.client;

import com.google.common.collect.ImmutableList;
import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.diagnostics.PerformanceHudConfig;
import com.soumyajit.compilium.extras.DisplayOptions.BorderlessAttachMode;
import com.soumyajit.compilium.extras.DisplayOptions.FullscreenMode;
import com.soumyajit.compilium.extras.DisplayOptions.HudDisplayMetrics;
import com.soumyajit.compilium.extras.DisplayOptions.HudTextGravity;
import com.soumyajit.compilium.extras.TrueDarknessEngine;
import me.jellysquid.mods.sodium.client.gui.options.OptionFlag;
import me.jellysquid.mods.sodium.client.gui.options.OptionGroup;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpact;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;
import me.jellysquid.mods.sodium.client.gui.options.OptionPage;
import me.jellysquid.mods.sodium.client.gui.options.control.ControlValueFormatter;
import me.jellysquid.mods.sodium.client.gui.options.control.CyclingControl;
import me.jellysquid.mods.sodium.client.gui.options.control.SliderControl;
import me.jellysquid.mods.sodium.client.gui.options.control.TickBoxControl;
import net.minecraft.network.chat.Component;
import org.embeddedt.embeddium.api.OptionGUIConstructionEvent;
import org.embeddedt.embeddium.client.gui.options.OptionIdentifier;
import org.embeddedt.embeddium.render.ShaderModBridge;

import java.util.ArrayList;
import java.util.List;

/**
 * Integrates all Compilium Video Settings, Extras, True Darkness, Entity Culling,
 * Performance HUD, and Adaptive options into the unified Video Settings screen
 * using Embeddium's {@link OptionGUIConstructionEvent} and {@link CompiliumOptionStorage}.
 */
public final class CompiliumVideoOptionsIntegration {
    public enum FpsDisplayOption {
        OFF("Off"),
        MINIMAL("Minimal"),
        DETAILED("Standard"),
        ADVANCED("Advanced");

        private final String label;
        FpsDisplayOption(String label) { this.label = label; }
        public String label() { return label; }
    }

    private static boolean initialized;

    private CompiliumVideoOptionsIntegration() { }

    public static void initialize() {
        if (initialized) return;
        initialized = true;
        OptionGUIConstructionEvent.BUS.addListener(CompiliumVideoOptionsIntegration::onGuiConstruction);
    }

    private static void onGuiConstruction(OptionGUIConstructionEvent event) {
        List<OptionPage> pages = event.getPages();
        pages.add(trueDarknessPage());
        pages.add(entityCullingPage());
        pages.add(graphicsExtrasPage());
        pages.add(performanceHudPage());
        pages.add(adaptiveAndOptimizationsPage());
    }

    // --- Options injected into General, Quality, and Performance pages ---

    public static OptionImpl<CompiliumOptionStorage.MutableView, FullscreenMode> createFullscreenModeOption() {
        return enumOption(
                "compilium.extras.fullscreen_mode",
                "Fullscreen Mode",
                "Select Windowed, Borderless Fullscreen (fast Alt-Tab), or Exclusive Fullscreen.",
                FullscreenMode.class,
                new Component[]{Component.literal("Windowed"), Component.literal("Borderless"), Component.literal("Fullscreen")},
                "extras.fullscreenMode",
                FullscreenMode::parse,
                OptionImpact.LOW
        );
    }

    public static OptionGroup createGeneralHudGroup() {
        return OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(FpsDisplayOption.class, CompiliumOptionStorage.INSTANCE)
                        .setName(Component.literal("Display FPS"))
                        .setTooltip(Component.literal("Toggle and select the Compilium Performance HUD mode (Off, Minimal, Standard, or Advanced)."))
                        .setControl(opt -> new CyclingControl<>(opt, FpsDisplayOption.class, new Component[]{
                                Component.literal("Off"), Component.literal("Minimal"),
                                Component.literal("Standard"), Component.literal("Advanced")
                        }))
                        .setBinding((view, val) -> {
                            if (val == FpsDisplayOption.OFF) {
                                view.set("extras.fpsOverlayEnabled", false);
                            } else {
                                view.set("extras.fpsOverlayEnabled", true);
                                view.set("extras.hudMode", val.name());
                            }
                        }, view -> {
                            if (!view.getBoolean("extras.fpsOverlayEnabled")) return FpsDisplayOption.OFF;
                            return switch (PerformanceHudConfig.Mode.parse(view.getString("extras.hudMode"))) {
                                case MINIMAL -> FpsDisplayOption.MINIMAL;
                                case DETAILED -> FpsDisplayOption.DETAILED;
                                case ADVANCED -> FpsDisplayOption.ADVANCED;
                            };
                        })
                        .setImpact(OptionImpact.LOW)
                        .build())
                .add(enumOption(
                        "compilium.extras.display_metrics",
                        "Display Metrics",
                        "Show system metrics (RAM, GPU when supported, or both) alongside the FPS counter.",
                        HudDisplayMetrics.class,
                        new Component[]{Component.literal("Off"), Component.literal("All"), Component.literal("GPU"), Component.literal("RAM")},
                        "extras.hudDisplayMetrics",
                        HudDisplayMetrics::parse,
                        OptionImpact.LOW
                ))
                .add(enumOption(
                        "compilium.extras.text_gravity",
                        "Text Gravity",
                        "Horizontal alignment of Performance HUD text (Left, Center, or Right).",
                        HudTextGravity.class,
                        new Component[]{Component.literal("Left"), Component.literal("Center"), Component.literal("Right")},
                        "extras.hudTextGravity",
                        HudTextGravity::parse,
                        OptionImpact.LOW
                ))
                .add(intSlider(
                        "Text Margin",
                        "Margin in GUI-scaled pixels from the screen edge for the Performance HUD.",
                        "extras.hudTextMargin", 0, 64, 1, " px", OptionImpact.LOW
                ))
                .add(boolOption(
                        "Use Text Shadow Box",
                        "Render an F3-style translucent shadow box behind Performance HUD text.",
                        "extras.hudTextShadowBox", OptionImpact.LOW
                ))
                .build();
    }

    public static OptionGroup createQualityFogAndCloudsGroup() {
        boolean shadersActive = ShaderModBridge.areShadersEnabled();
        return OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(boolean.class, CompiliumOptionStorage.INSTANCE)
                        .setName(Component.literal("Fog"))
                        .setTooltip(Component.literal(shadersActive
                                ? "Disabled while shaders are active (shader pack controls atmospheric fog)."
                                : "Enable or disable terrain fog (preserves water, lava, blindness, and darkness effects)."))
                        .setControl(TickBoxControl::new)
                        .setEnabled(!shadersActive)
                        .setBinding((v, val) -> v.set("extras.fogEnabled", val), v -> v.getBoolean("extras.fogEnabled"))
                        .setImpact(OptionImpact.LOW)
                        .build())
                .add(intSlider(
                        "Cloud Height",
                        "Vertical height of the Overworld cloud layer in blocks (0 = Y=0; vanilla default: 192).",
                        "extras.cloudHeight", 0, 512, 4, " blocks", OptionImpact.LOW
                ))
                .build();
    }

    public static OptionImpl<CompiliumOptionStorage.MutableView, Boolean> createFontShadowsOption() {
        return boolOption(
                "Font Shadows",
                "Render drop shadows behind Minecraft text. Disabling can slightly reduce UI text draw calls.",
                "extras.fontShadowsEnabled",
                OptionImpact.LOW
        );
    }

    // --- Dedicated Compilium OptionPages ---

    public static OptionPage trueDarknessPage() {
        boolean shadersActive = ShaderModBridge.areShadersEnabled();
        List<OptionGroup> groups = new ArrayList<>();

        groups.add(OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(TrueDarknessEngine.Mode.class, CompiliumOptionStorage.INSTANCE)
                        .setName(Component.literal("Darkness Mode"))
                        .setTooltip(Component.literal(shadersActive
                                ? "Disabled while Oculus/Zepholume shaders are active (shader pack owns lighting)."
                                : "Lowers minimum ambient light floor in dark caves and nights while preserving block lights."))
                        .setControl(opt -> new CyclingControl<>(opt, TrueDarknessEngine.Mode.class, new Component[]{
                                Component.literal("Off"), Component.literal("Dim"), Component.literal("Dark"),
                                Component.literal("Total Darkness"), Component.literal("Pitch Black")
                        }))
                        .setEnabled(!shadersActive)
                        .setBinding((v, val) -> v.set("darkness.mode", val.name()),
                                v -> TrueDarknessEngine.Mode.parse(v.getString("darkness.mode")))
                        .setImpact(OptionImpact.LOW)
                        .build())
                .add(boolOption("Block Light Only", "Only darken texels with zero block light.", "darkness.blockLightOnly", OptionImpact.LOW, !shadersActive))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Enable on Overworld", "Apply True Darkness in the Overworld.", "darkness.enableOnOverworld", OptionImpact.LOW, !shadersActive))
                .add(boolOption("Enable on Nether", "Apply True Darkness in the Nether.", "darkness.enableOnNether", OptionImpact.LOW, !shadersActive))
                .add(intSlider("Nether Fog Brightness", "Nether fog brightness percentage when True Darkness is active.", "darkness.netherFogBrightness", 0, 100, 1, "%", OptionImpact.LOW, !shadersActive))
                .add(boolOption("Enable on End", "Apply True Darkness in the End.", "darkness.enableOnEnd", OptionImpact.LOW, !shadersActive))
                .add(intSlider("End Fog Brightness", "End fog brightness percentage when True Darkness is active.", "darkness.endFogBrightness", 0, 100, 1, "%", OptionImpact.LOW, !shadersActive))
                .add(boolOption("Enable on Skyless Dimensions", "Apply True Darkness in modded dimensions without skylight.", "darkness.enableOnSkyless", OptionImpact.LOW, !shadersActive))
                .add(boolOption("Enable in Other Dimensions", "Apply True Darkness by default in other modded dimensions.", "darkness.enableInOtherDimensions", OptionImpact.LOW, !shadersActive))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Use Moon Phases", "Scale Overworld night brightness with the current moon phase.", "darkness.useMoonPhases", OptionImpact.LOW, !shadersActive))
                .add(intSlider("New Moon Brightness (Min)", "Minimum night ambient brightness during a new moon.", "darkness.newMoonBrightness", 0, 100, 1, "%", OptionImpact.LOW, !shadersActive))
                .add(intSlider("Full Moon Brightness (Max)", "Maximum night ambient brightness during a full moon.", "darkness.fullMoonBrightness", 0, 100, 1, "%", OptionImpact.LOW, !shadersActive))
                .build());

        return new OptionPage(OptionIdentifier.create("compilium", "true_darkness"), Component.literal("True Darkness"), ImmutableList.copyOf(groups));
    }

    public static OptionPage entityCullingPage() {
        List<OptionGroup> groups = new ArrayList<>();

        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Use Max Entity Distance", "Cull entities beyond the configured horizontal/vertical distance.", "culling.useMaxEntityDistance", OptionImpact.MEDIUM))
                .add(intSlider("Entities Max Distance (Horizontal)", "Maximum horizontal entity render distance in blocks.", "culling.entityMaxDistanceHorizontal", 16, 256, 8, " blocks", OptionImpact.MEDIUM))
                .add(intSlider("Entities Max Distance (Vertical)", "Maximum vertical entity render distance in blocks.", "culling.entityMaxDistanceVertical", 16, 256, 4, " blocks", OptionImpact.MEDIUM))
                .build());

        boolean shadersActive = ShaderModBridge.areShadersEnabled();
        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Use Max Block Entity Distance", "Cull block entities beyond the configured horizontal/vertical distance.", "culling.useMaxBlockEntityDistance", OptionImpact.MEDIUM))
                .add(intSlider("Block Entities Max Distance (Horizontal)", "Maximum horizontal block-entity render distance in blocks.", "culling.blockEntityMaxDistanceHorizontal", 16, 256, 8, " blocks", OptionImpact.MEDIUM))
                .add(intSlider("Block Entities Max Distance (Vertical)", "Maximum vertical block-entity render distance in blocks.", "culling.blockEntityMaxDistanceVertical", 16, 256, 4, " blocks", OptionImpact.MEDIUM))
                .add(intSlider("Block Entity Spherical Cap", "Optional spherical distance cap in blocks for default vanilla checks (0 = disabled). Suspended while shaders are active.", "rendering.blockEntityDistanceCap", 0, 256, 8, " blocks", OptionImpact.LOW, !shadersActive))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(pctDoubleSlider("Global Entity Distance Scale", "Scale vanilla entity view distance.", "rendering.entityScale", 25, 100, 5))
                .add(pctDoubleSlider("Hostile Entity Scale", "Distance multiplier for hostile mobs.", "rendering.hostileEntityScale", 25, 100, 5))
                .add(pctDoubleSlider("Passive Entity Scale", "Distance multiplier for passive mobs.", "rendering.passiveEntityScale", 25, 100, 5))
                .add(pctDoubleSlider("Item Entity Scale", "Distance multiplier for dropped items and XP orbs.", "rendering.itemEntityScale", 25, 100, 5))
                .build());

        return new OptionPage(OptionIdentifier.create("compilium", "entity_culling"), Component.literal("Entity Culling"), ImmutableList.copyOf(groups));
    }

    public static OptionPage graphicsExtrasPage() {
        List<OptionGroup> groups = new ArrayList<>();
        boolean shadersActive = ShaderModBridge.areShadersEnabled();

        groups.add(OptionGroup.createBuilder()
                .add(enumOption(
                        "compilium.extras.f11_mode",
                        "F11 Borderless Mode",
                        "Control how F11 behaves: Off (vanilla), Attach (cycle), or Replace (toggle borderless).",
                        BorderlessAttachMode.class,
                        new Component[]{Component.literal("Off"), Component.literal("Attach"), Component.literal("Replace")},
                        "extras.borderlessAttachModeF11",
                        BorderlessAttachMode::parse,
                        OptionImpact.LOW
                ))
                .add(boolOption("Fast Language Reload", "Reload only language tables instead of all resource packs.", "extras.fastLanguageReload", OptionImpact.LOW))
                .add(boolOption("Overworld Fog", "Enable terrain fog in the Overworld (requires global Fog ON).", "extras.overworldFogEnabled", OptionImpact.LOW, !shadersActive))
                .add(boolOption("Nether Fog", "Enable terrain fog in the Nether (requires global Fog ON).", "extras.netherFogEnabled", OptionImpact.LOW, !shadersActive))
                .add(boolOption("End Fog", "Enable terrain fog in the End (requires global Fog ON).", "extras.endFogEnabled", OptionImpact.LOW, !shadersActive))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Zoom Keybind", "Enable Compilium camera zoom (default C key).", "extras.zoomEnabled", OptionImpact.LOW))
                .add(doubleSlider("Zoom Magnification", "Camera zoom magnification divisor.", "extras.zoomFactor", 1.5, 12.0, 0.5, "x"))
                .add(boolOption("Show Coordinates", "Display compact XYZ coordinates on screen.", "extras.showCoordinates", OptionImpact.LOW))
                .add(boolOption("Show In-Game Clock", "Display in-game day and time clock on screen.", "extras.showClock", OptionImpact.LOW))
                .add(intSlider("Cloud Distance Cap", "Manual cloud render distance cap in chunks (0 = use Embeddium/vanilla default).", "extras.cloudDistanceChunks", 0, 32, 1, " chunks", OptionImpact.LOW))
                .add(boolOption("Texture Animations", "Allow animated texture atlas frame uploads.", "extras.textureAnimationsEnabled", OptionImpact.MEDIUM))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(intSlider("Particle Distance Cap", "Maximum particle spawn distance in blocks (0 = unlimited).", "extras.particleDistanceCap", 0, 128, 4, " blocks", OptionImpact.LOW))
                .add(boolOption("Weather Particles", "Allow rain and splash particles.", "extras.weatherParticlesEnabled", OptionImpact.LOW))
                .add(boolOption("Ambient Particles", "Allow ambient block particle ticks.", "extras.ambientParticlesEnabled", OptionImpact.LOW))
                .add(boolOption("Smoke Particles", "Allow smoke and campfire smoke particles.", "extras.smokeParticlesEnabled", OptionImpact.LOW))
                .add(boolOption("Explosion Particles", "Allow explosion and poof particles.", "extras.explosionParticlesEnabled", OptionImpact.LOW))
                .add(boolOption("Potion Particles", "Allow potion and spell particles.", "extras.potionParticlesEnabled", OptionImpact.LOW))
                .add(boolOption("Firework Particles", "Allow firework spark and flash particles.", "extras.fireworkParticlesEnabled", OptionImpact.LOW))
                .add(boolOption("Portal Particles", "Allow nether/reverse portal particles.", "extras.portalParticlesEnabled", OptionImpact.LOW))
                .build());

        return new OptionPage(OptionIdentifier.create("compilium", "graphics_extras"), Component.literal("Graphics Extras"), ImmutableList.copyOf(groups));
    }

    public static OptionPage performanceHudPage() {
        List<OptionGroup> groups = new ArrayList<>();

        groups.add(OptionGroup.createBuilder()
                .add(enumOption(
                        "compilium.hud.position",
                        "HUD Corner",
                        "Screen corner anchor for the Performance HUD.",
                        PerformanceHudConfig.Position.class,
                        new Component[]{Component.literal("Top-Left"), Component.literal("Top-Right"), Component.literal("Bottom-Left"), Component.literal("Bottom-Right")},
                        "extras.hudPosition",
                        PerformanceHudConfig.Position::parse,
                        OptionImpact.LOW
                ))
                .add(boolOption("Time-based Rolling Stats", "Compute HUD averages and low-FPS over a time-based rolling window.", "extras.hudUse15SecondWindow", OptionImpact.LOW))
                .add(intSlider("Rolling Window Duration", "Time window in seconds when time-based rolling stats is active; bounded by available samples.", "extras.hudRollingWindowSeconds", 1, 60, 1, " s", OptionImpact.LOW))
                .add(intSlider("Update Interval", "HUD refresh interval in milliseconds (minimum effective cadence: 500 ms).", "extras.hudUpdateIntervalMs", 50, 2000, 50, " ms", OptionImpact.LOW))
                .add(intSlider("Sample Window Size", "Number of recent frame intervals used when sample-based mode is active.", "extras.hudSampleWindowSize", 60, 1000, 20, " frames", OptionImpact.LOW))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Show Average FPS", "Show rolling average FPS.", "extras.hudShowAverageFps", OptionImpact.LOW))
                .add(boolOption("Show 1% Low FPS", "Show 1% low FPS.", "extras.hudShowOnePercentLow", OptionImpact.LOW))
                .add(boolOption("Show 0.1% Low FPS", "Show 0.1% low FPS in Advanced mode.", "extras.hudShowPointOnePercentLow", OptionImpact.LOW))
                .add(boolOption("Show Frame Time", "Show the latest wall-clock frame interval in milliseconds; this is not CPU or GPU execution time.", "extras.hudShowFrameTime", OptionImpact.LOW))
                .add(boolOption("Show P95 / P99", "Show P95 and P99 frame-time percentiles in Advanced mode.", "extras.hudShowPercentiles", OptionImpact.LOW))
                .add(boolOption("Show Configured Profile", "Show configured Compilium performance profile.", "extras.hudShowProfile", OptionImpact.LOW))
                .add(boolOption("Show Adaptive Status", "Show CAIE status in Advanced mode.", "extras.hudShowAdaptiveStatus", OptionImpact.LOW))
                .add(boolOption("Show Core Options Count", "Show the number of configured core optimization switches in Advanced mode; this does not assert they are active.", "extras.hudShowOptimizations", OptionImpact.LOW))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Frame-Time Graph", "Show frame-time history bar graph.", "extras.hudGraphVisible", OptionImpact.LOW))
                .add(intSlider("Graph Length", "Number of frames shown in the frame-time graph.", "extras.hudGraphLength", 30, 240, 10, " frames", OptionImpact.LOW))
                .add(pctDoubleSlider("HUD Scale", "Performance HUD scale percentage.", "extras.hudScale", 50, 200, 10))
                .add(boolOption("HUD Background", "Render a translucent backdrop behind the Performance HUD (overridden by Text Shadow Box).", "extras.hudBackgroundVisible", OptionImpact.LOW))
                .add(pctDoubleSlider("Background Opacity", "Performance HUD backdrop opacity.", "extras.hudBackgroundOpacity", 0, 95, 5))
                .add(boolOption("HUD Text Shadow", "Render drop shadows on Performance HUD text.", "extras.hudTextShadow", OptionImpact.LOW))
                .add(boolOption("Dynamic FPS Color", "Colorize primary FPS readout against target FPS.", "extras.hudDynamicColor", OptionImpact.LOW))
                .add(boolOption("Hide on F3", "Hide Performance HUD when F3 debug screen is open.", "extras.hudHideOnF3", OptionImpact.LOW))
                .add(boolOption("Hide on F1", "Hide Performance HUD when F1 hides vanilla HUD.", "extras.hudHideOnF1", OptionImpact.LOW))
                .build());

        return new OptionPage(OptionIdentifier.create("compilium", "hud_and_debug"), Component.literal("HUD & Debug"), ImmutableList.copyOf(groups));
    }

    public static OptionPage adaptiveAndOptimizationsPage() {
        List<OptionGroup> groups = new ArrayList<>();

        groups.add(OptionGroup.createBuilder()
                .add(enumOption(
                        "compilium.adaptive.profile",
                        "Performance Profile",
                        "Behavioral policy (quality budget, cooldown, exploration). Independent of Target FPS. Does NOT auto-enable Adaptive Controller or action permissions.",
                        PerformanceProfile.class,
                        new Component[]{
                                Component.literal("Conservative"), Component.literal("Balanced"),
                                Component.literal("Performance"), Component.literal("Aggressive"), Component.literal("Custom")
                        },
                        "general.profile",
                        s -> PerformanceProfile.fromNameOrTarget(s, 60),
                        OptionImpact.MEDIUM
                ))
                .add(OptionImpl.createBuilder(int.class, CompiliumOptionStorage.INSTANCE)
                        .setName(Component.literal("Target FPS"))
                        .setTooltip(Component.literal("Adaptive controller target frame rate (20-240 FPS; distinct from Max Framerate cap). Preserves your selected Performance Profile."))
                        .setControl(opt -> new SliderControl(opt, 20, 240, 5, v -> Component.literal(v + " FPS")))
                        .setBinding((v, val) -> v.set("adaptive.targetFps", val), v -> v.getInt("adaptive.targetFps"))
                        .setImpact(OptionImpact.MEDIUM)
                        .build())
                .add(boolOption("Frame Diagnostics", "Record detailed frame timings for the Performance HUD and benchmarks.", "general.developmentDiagnostics", OptionImpact.LOW))
                .add(boolOption("Adaptive Controller", "Enable CAIE adaptive performance engine (operates autonomously when at least one action is permitted below).", "adaptive.enabled", OptionImpact.HIGH))
                .add(boolOption("Persistent Learning", "Save anonymous local adaptive learning state.", "adaptive.persistLearning", OptionImpact.LOW))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(boolOption("Allow Ambient Particles", "Permit CAIE to temporarily reduce cosmetic ambient particle budget under load.", "adaptive.allowAmbientParticles", OptionImpact.LOW))
                .add(boolOption("Allow Entity Distance", "Permit CAIE to temporarily scale entity render distance under entity load.", "adaptive.allowEntityDistance", OptionImpact.MEDIUM))
                .add(boolOption("Allow Cloud Distance", "Permit CAIE to temporarily reduce Embeddium cloud render distance.", "adaptive.allowCloudDistance", OptionImpact.LOW))
                .add(boolOption("Allow Section Distance", "Permit CAIE to temporarily trim Embeddium chunk-section render distance.", "adaptive.allowSectionDistance", OptionImpact.HIGH))
                .add(boolOption("Allow Entity Shadows", "Permit CAIE to temporarily disable vanilla entity ground shadows under entity load.", "adaptive.allowEntityShadows", OptionImpact.LOW))
                .add(boolOption("Allow Block Entity Distance", "Permit CAIE to temporarily scale block-entity view distance.", "adaptive.allowBlockEntityDistance", OptionImpact.MEDIUM))
                .add(boolOption("Allow Texture Animations", "Permit CAIE to temporarily throttle animated texture atlas uploads.", "adaptive.allowTextureAnimations", OptionImpact.LOW))
                .add(boolOption("Allow Ambient Ticks", "Permit CAIE to temporarily reduce client ambient block particle ticks.", "adaptive.allowAmbientTicks", OptionImpact.LOW))
                .add(boolOption("Allow Diagnostic Throttling", "Permit CAIE to throttle its own frame-prediction cadence.", "adaptive.allowDiagnosticThrottling", OptionImpact.LOW))
                .build());

        groups.add(OptionGroup.createBuilder()
                .add(intSlider("Min Ambient Particle Budget", "Lowest ambient particle admissions per tick permitted to CAIE.", "adaptive.minimumAmbientParticleBudget", 0, 512, 8, "", OptionImpact.LOW))
                .add(pctDoubleSlider("Min Entity Distance Scale", "Lowest temporary entity distance scale permitted to CAIE.", "adaptive.minimumEntityDistance", 25, 100, 5))
                .add(intSlider("Min Cloud Distance", "Lowest temporary cloud render distance permitted to CAIE.", "adaptive.minimumCloudChunks", 1, 32, 1, " chunks", OptionImpact.LOW))
                .add(pctDoubleSlider("Min Section Distance Scale", "Lowest temporary chunk-section distance factor permitted to CAIE.", "adaptive.minimumSectionScale", 50, 100, 5))
                .add(pctDoubleSlider("Min Block Entity Scale", "Lowest temporary block-entity view distance scale permitted to CAIE.", "adaptive.minimumBlockEntityScale", 25, 100, 5))
                .add(intSlider("Max Texture Anim Interval", "Highest texture animation tick interval permitted to CAIE (1=normal, 4=quarter).", "adaptive.maxTextureAnimationInterval", 1, 8, 1, "x", OptionImpact.LOW))
                .add(pctDoubleSlider("Min Ambient Tick Scale", "Lowest client ambient tick scale permitted to CAIE.", "adaptive.minimumAmbientTickScale", 25, 100, 5))
                .build());

        return new OptionPage(OptionIdentifier.create("compilium", "adaptive_engine"), Component.literal("Adaptive Engine"), ImmutableList.copyOf(groups));
    }

    public static OptionGroup createAdvancedOptimizationsGroup() {
        return OptionGroup.createBuilder()
                .add(boolOption("Skip Empty Particle Buckets", "Skip empty particle render buckets before shader setup.", "optimization.skipEmptyParticleBuckets", OptionImpact.LOW))
                .add(boolOption("Particle Provider Cache", "Cache ParticleType to ParticleProvider lookups.", "optimization.particleProviderCache", OptionImpact.LOW))
                .add(boolOption("Zero-Alloc Entity Culling", "Eliminate AABB.inflate allocations during entity culling (disabled automatically if EntityCulling is installed).", "optimization.entityCullingNoAlloc", OptionImpact.LOW))
                .add(boolOption("Zero-Alloc BE Distance", "Eliminate Vec3 allocations in block entity distance checks.", "optimization.blockEntityDistanceNoAlloc", OptionImpact.LOW))
                .add(boolOption("Font Width Cache", "Bounded render-thread cache for Font.width(String).", "optimization.fontWidthCache", OptionImpact.LOW))
                .add(boolOption("Zero-Alloc Text Width", "Eliminate MutableFloat/lambda allocations in StringSplitter.", "optimization.stringSplitterWidthNoAlloc", OptionImpact.LOW))
                .add(boolOption("Zero-Alloc Text Split", "Eliminate allocations in plainTailByWidth/componentStyleAtWidth.", "optimization.stringSplitterExtendedNoAlloc", OptionImpact.LOW))
                .add(boolOption("Zero-Alloc Nametag Check", "Avoid StringBuilder allocation in nametag checks.", "optimization.entityNameTagNoAlloc", OptionImpact.LOW))
                .build();
    }

    // --- Helper builders ---

    private static OptionImpl<CompiliumOptionStorage.MutableView, Boolean> boolOption(
            String name, String tooltip, String key, OptionImpact impact
    ) {
        return boolOption(name, tooltip, key, impact, true);
    }

    private static OptionImpl<CompiliumOptionStorage.MutableView, Boolean> boolOption(
            String name, String tooltip, String key, OptionImpact impact, boolean enabled
    ) {
        return OptionImpl.createBuilder(boolean.class, CompiliumOptionStorage.INSTANCE)
                .setName(Component.literal(name))
                .setTooltip(Component.literal(enabled ? tooltip : tooltip + " Unavailable while shaders are active."))
                .setControl(TickBoxControl::new)
                .setEnabled(enabled)
                .setBinding((v, val) -> v.set(key, val), v -> v.getBoolean(key))
                .setImpact(impact)
                .build();
    }

    private static OptionImpl<CompiliumOptionStorage.MutableView, Integer> intSlider(
            String name, String tooltip, String key, int min, int max, int step, String suffix, OptionImpact impact
    ) {
        return intSlider(name, tooltip, key, min, max, step, suffix, impact, true);
    }

    private static OptionImpl<CompiliumOptionStorage.MutableView, Integer> intSlider(
            String name, String tooltip, String key, int min, int max, int step, String suffix, OptionImpact impact, boolean enabled
    ) {
        return OptionImpl.createBuilder(int.class, CompiliumOptionStorage.INSTANCE)
                .setName(Component.literal(name))
                .setTooltip(Component.literal(enabled ? tooltip : tooltip + " Unavailable while shaders are active."))
                .setControl(opt -> new SliderControl(opt, min, max, step, v -> Component.literal(v + suffix)))
                .setEnabled(enabled)
                .setBinding((v, val) -> v.set(key, val), v -> Math.max(min, Math.min(max, v.getInt(key))))
                .setImpact(impact)
                .build();
    }

    private static OptionImpl<CompiliumOptionStorage.MutableView, Integer> pctDoubleSlider(
            String name, String tooltip, String key, int minPct, int maxPct, int stepPct
    ) {
        return OptionImpl.createBuilder(int.class, CompiliumOptionStorage.INSTANCE)
                .setName(Component.literal(name))
                .setTooltip(Component.literal(tooltip))
                .setControl(opt -> new SliderControl(opt, minPct, maxPct, stepPct, ControlValueFormatter.percentage()))
                .setBinding((v, val) -> v.set(key, val / 100.0D), v -> Math.max(minPct, Math.min(maxPct, (int) Math.round(v.getDouble(key) * 100.0D))))
                .setImpact(OptionImpact.LOW)
                .build();
    }

    private static OptionImpl<CompiliumOptionStorage.MutableView, Integer> doubleSlider(
            String name, String tooltip, String key, double min, double max, double step, String suffix
    ) {
        int scale = (int) Math.round(1.0D / step);
        int iMin = (int) Math.round(min * scale);
        int iMax = (int) Math.round(max * scale);
        return OptionImpl.createBuilder(int.class, CompiliumOptionStorage.INSTANCE)
                .setName(Component.literal(name))
                .setTooltip(Component.literal(tooltip))
                .setControl(opt -> new SliderControl(opt, iMin, iMax, 1, v -> Component.literal(String.format(java.util.Locale.ROOT, "%.1f%s", v / (double) scale, suffix))))
                .setBinding((v, val) -> v.set(key, val / (double) scale), v -> Math.max(iMin, Math.min(iMax, (int) Math.round(v.getDouble(key) * scale))))
                .setImpact(OptionImpact.LOW)
                .build();
    }

    private static <E extends Enum<E>> OptionImpl<CompiliumOptionStorage.MutableView, E> enumOption(
            String idUnused,
            String name,
            String tooltip,
            Class<E> enumClass,
            Component[] labels,
            String key,
            java.util.function.Function<String, E> parser,
            OptionImpact impact
    ) {
        return OptionImpl.createBuilder(enumClass, CompiliumOptionStorage.INSTANCE)
                .setName(Component.literal(name))
                .setTooltip(Component.literal(tooltip))
                .setControl(opt -> new CyclingControl<>(opt, enumClass, labels))
                .setBinding((v, val) -> v.set(key, val.name()), v -> parser.apply(v.getString(key)))
                .setImpact(impact)
                .build();
    }
}
