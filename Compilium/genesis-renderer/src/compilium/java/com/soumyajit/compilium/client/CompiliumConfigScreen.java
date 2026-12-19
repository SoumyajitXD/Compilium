package com.soumyajit.compilium.client;

import com.soumyajit.compilium.config.CompiliumConfigSchema;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.config.ConfigTransactions;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import com.soumyajit.compilium.diagnostics.PerformanceHudConfig;
import com.soumyajit.compilium.extras.DisplayOptions;
import com.soumyajit.compilium.extras.TrueDarknessEngine;
import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.ParticleRenderOptimizer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Client-only performance intelligence dashboard backed exclusively by the
 * authoritative {@link CompiliumConfigService} persist-before-publish pipeline.
 */
public final class CompiliumConfigScreen extends Screen {
    private static final String PREFIX = "compilium.settings.";
    private static final String[] CATEGORY_LABELS = {
            "General", "Quality", "Performance", "Adaptive Engine", "Extras", "True Darkness", "Entity Culling", "Diagnostics"
    };

    private record ControlEntry(
            String key,
            String searchText,
            String tooltip,
            boolean restartRequired,
            ControlBuilder builder
    ) { }

    @FunctionalInterface
    private interface ControlBuilder {
        void build(int y);
    }

    private final Screen parent;
    private final CompiliumConfigService configService;
    private CompiliumConfigService.EditSession session;

    private int category;
    private int page;
    private int x, rowWidth, rowY, rows;
    private EditBox searchBox;
    private String searchQuery = "";
    private String status = "";
    private int statusColor = 0xFFDD77;
    private boolean conflictDetected;

    public CompiliumConfigScreen(Screen parent) {
        this(parent, CompiliumConfigService.initializeGlobal(FMLPaths.CONFIGDIR.get()));
    }

    public CompiliumConfigScreen(Screen parent, CompiliumConfigService configService) {
        super(text("title"));
        this.parent = parent;
        this.configService = Objects.requireNonNull(configService, "configService");
        if (!configService.recoveryRequired()) {
            this.session = configService.beginEdit();
        } else {
            this.status = "Config recovery required; restart or repair settings file.";
            this.statusColor = 0xFF5555;
        }
    }

    @Override
    protected void init() {
        rowWidth = Math.max(160, Math.min(360, width - 20));
        x = (width - rowWidth) / 2;

        String prevSearch = searchBox != null ? searchBox.getValue() : searchQuery;
        searchBox = new EditBox(font, x, 34, rowWidth, 18, Component.literal("Search settings"));
        searchBox.setMaxLength(128);
        searchBox.setHint(Component.literal("Search settings..."));
        searchBox.setValue(prevSearch);
        searchBox.setResponder(q -> {
            if (!Objects.equals(searchQuery, q)) {
                searchQuery = q;
                page = 0;
                rebuild();
            }
        });
        addRenderableWidget(searchBox);

        rowY = 56;
        int panelReserve = (category == 0 && searchQuery.isBlank()) ? 44 : (category == 7 && searchQuery.isBlank() ? 104 : 0);
        rows = Math.max(1, Math.min(12, (height - rowY - 68 - panelReserve) / 22));

        List<ControlEntry> entries = visibleEntries();
        int count = entries.size();
        int pages = Math.max(1, (count + rows - 1) / rows);
        page = Math.max(0, Math.min(page, pages - 1));
        for (int i = page * rows; i < Math.min(count, (page + 1) * rows); i++) {
            entries.get(i).builder().build(rowY + (i - page * rows) * 22);
        }

        int bottom = height - 46;
        int quarter = (rowWidth - 12) / 4;
        addRenderableWidget(Button.builder(Component.literal("< Cat"), b -> changeCategory(-1))
                .bounds(x, bottom, quarter, 20).build());
        Button prevPageBtn = Button.builder(Component.literal("< Page"), b -> {
            page = Math.floorMod(page - 1, pages);
            rebuild();
        }).bounds(x + quarter + 4, bottom, quarter, 20).build();
        prevPageBtn.active = pages > 1;
        addRenderableWidget(prevPageBtn);

        Button nextPageBtn = Button.builder(Component.literal("Page >"), b -> {
            page = (page + 1) % pages;
            rebuild();
        }).bounds(x + 2 * (quarter + 4), bottom, quarter, 20).build();
        nextPageBtn.active = pages > 1;
        addRenderableWidget(nextPageBtn);

        addRenderableWidget(Button.builder(Component.literal("Cat >"), b -> changeCategory(1))
                .bounds(x + 3 * (quarter + 4), bottom, quarter, 20).build());

        int third = (rowWidth - 8) / 3;
        Button applyBtn = Button.builder(Component.literal("Apply"), b -> applyChanges())
                .bounds(x, height - 23, third, 20).build();
        applyBtn.active = session != null && session.isDirty() && !conflictDetected;
        addRenderableWidget(applyBtn);

        Button resetBtn = Button.builder(
                Component.literal(conflictDetected ? "Reload Session" : "Reset edits"),
                b -> {
                    if (conflictDetected) {
                        reopenSession();
                    } else if (session != null) {
                        session.resetEdits();
                        status = "Staged edits reset";
                        statusColor = 0xFFDD77;
                        rebuild();
                    }
                }).bounds(x + third + 4, height - 23, third, 20).build();
        resetBtn.active = conflictDetected || (session != null && session.isDirty());
        addRenderableWidget(resetBtn);

        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
                .bounds(x + 2 * (third + 4), height - 23, third, 20).build());
    }

    private List<ControlEntry> visibleEntries() {
        List<ControlEntry> all = new ArrayList<>();
        if (!searchQuery.isBlank()) {
            for (int c = 0; c < CATEGORY_LABELS.length; c++) {
                buildEntriesForCategory(c, all);
            }
            String q = searchQuery.trim().toLowerCase(Locale.ROOT);
            return all.stream()
                    .filter(e -> e.searchText().toLowerCase(Locale.ROOT).contains(q))
                    .toList();
        }
        buildEntriesForCategory(category, all);
        return all;
    }

    private void buildEntriesForCategory(int cat, List<ControlEntry> out) {
        switch (cat) {
            case 0 -> { // General
                out.add(entry("general.profile", "Profile Preset",
                        "Select behavioral profile preset (CONSERVATIVE, BALANCED, PERFORMANCE, AGGRESSIVE, CUSTOM).",
                        y -> button(y, profileLabel(), "Select behavioral profile preset.", () -> {
                            if (session == null) return;
                            PerformanceProfile current = PerformanceProfile.fromNameOrTarget(
                                    session.getString("general.profile"), session.getInt("adaptive.targetFps"));
                            PerformanceProfile next = current.nextPreset();
                            session.set("general.profile", next.name());
                            if (next.targetFps() > 0) {
                                session.set("adaptive.targetFps", next.targetFps());
                            }
                        })));
                out.add(entry("adaptive.targetFps", "Target FPS",
                        "Adaptive controller frame-rate target (20-240 FPS; preserves Performance Profile).",
                        y -> button(y, Component.literal("Target FPS: " + getInt("adaptive.targetFps")),
                                "Adaptive controller frame-rate target (preserves Performance Profile).", () -> {
                                    if (session == null) return;
                                    int current = session.getInt("adaptive.targetFps");
                                    int next = current >= 240 ? 20 : Math.min(240, current + 5);
                                    session.set("adaptive.targetFps", next);
                                })));
                out.add(toggleEntry("extras.fpsOverlayEnabled", "FPS & Frame-Time Overlay",
                        "Show compact FPS, frame-time, and active adaptive action overlay."));
                out.add(entry("actions.restoreDefaults", "Restore Defaults",
                        "Stage default values for all Compilium settings (requires Apply).",
                        y -> button(y, Component.literal("Restore Defaults (staged)"),
                                "Stage default values for all settings.", this::confirmDefaults)));
            }
            case 1 -> { // Quality
                out.add(decimalEntry("rendering.entityScale", "Global Entity Scale", 0.05, 0.25, 1.00));
                out.add(decimalEntry("rendering.hostileEntityScale", "Hostile Entity Scale", 0.05, 0.25, 1.00));
                out.add(decimalEntry("rendering.passiveEntityScale", "Passive Entity Scale", 0.05, 0.25, 1.00));
                out.add(decimalEntry("rendering.ambientEntityScale", "Ambient Entity Scale", 0.05, 0.25, 1.00));
                out.add(decimalEntry("rendering.projectileEntityScale", "Projectile Entity Scale", 0.05, 0.25, 1.00));
                out.add(decimalEntry("rendering.itemEntityScale", "Item Entity Scale", 0.05, 0.25, 1.00));
                out.add(decimalEntry("rendering.miscEntityScale", "Misc Entity Scale", 0.05, 0.25, 1.00));
                out.add(entry("rendering.entityDistanceExemptions", "Entity Exemptions",
                        "Edit entity distance exemptions (staged into current transaction).",
                        y -> button(y, Component.literal("Entity Exemptions (" + getListSize("rendering.entityDistanceExemptions") + ")"),
                                "Edit entity IDs/namespaces exempt from distance scaling.", () -> {
                                    if (minecraft != null && session != null) {
                                        minecraft.setScreen(new CompiliumExemptionScreen(
                                                this,
                                                Component.literal("Entity Distance Exemptions"),
                                                session.getStringList("rendering.entityDistanceExemptions"),
                                                list -> session.set("rendering.entityDistanceExemptions", list),
                                                EntityDistanceOptimizer::isValidExemptionSyntax));
                                    }
                                })));
                out.add(intEntry("rendering.blockEntityDistanceCap", "Block Entity Cap", 16, 0, 256));
                out.add(entry("rendering.blockEntityDistanceExemptions", "Block Entity Exemptions",
                        "Edit block entity distance exemptions (staged into current transaction).",
                        y -> button(y, Component.literal("Block Entity Exemptions (" + getListSize("rendering.blockEntityDistanceExemptions") + ")"),
                                "Edit block entity IDs/namespaces exempt from distance cap.", () -> {
                                    if (minecraft != null && session != null) {
                                        minecraft.setScreen(new CompiliumExemptionScreen(
                                                this,
                                                Component.literal("Block Entity Exemptions"),
                                                session.getStringList("rendering.blockEntityDistanceExemptions"),
                                                list -> session.set("rendering.blockEntityDistanceExemptions", list),
                                                BlockEntityDistanceOptimizer::isValidExemptionSyntax));
                                    }
                                })));
                out.add(toggleEntry("rendering.limitCosmeticParticles", "Limit Cosmetic Particles", null));
                out.add(intEntry("rendering.cosmeticParticleBudget", "Cosmetic Particle Budget", 32, 0, 4096));
            }
            case 2 -> { // Performance
                out.add(entry("optimization.recommended", "Enable Recommended Optimizations",
                        "Stage all compatible, quality-preserving core optimizations (use Apply to save or Cancel to discard).",
                        y -> button(y, Component.literal("Enable Recommended Optimizations"),
                                "Enable compatible, quality-preserving core optimizations without altering visual quality.", () -> {
                                    if (session == null) return;
                                    var res = CompiliumConfigService.stageRecommendedOptimizations(
                                            session, CompiliumClient.captureEnvironment());
                                    status = "Staged " + res.enabledKeys().size() + " optimizations ("
                                            + res.compatibilityRestrictedKeys().size() + " compat-restricted). Click Apply to save.";
                                    statusColor = 0x77EE88;
                                })));
                out.add(toggleEntry("optimization.skipEmptyParticleBuckets", "Skip Empty Particle Buckets", null));
                out.add(toggleEntry("optimization.particleProviderCache", "Particle Provider Cache", null));
                out.add(toggleEntry("optimization.entityCullingNoAlloc", "Entity Culling (No-Alloc)", null));
                out.add(toggleEntry("optimization.blockEntityDistanceNoAlloc", "Block Entity Distance (No-Alloc)", null));
                out.add(toggleEntry("optimization.fontWidthCache", "Font Width Cache", null));
                out.add(toggleEntry("optimization.stringSplitterWidthNoAlloc", "StringSplitter Width (No-Alloc)", null));
                out.add(toggleEntry("optimization.stringSplitterExtendedNoAlloc", "StringSplitter Extended (No-Alloc)", null));
                out.add(toggleEntry("optimization.entityNameTagNoAlloc", "Entity Nametag (No-Alloc)", null));
            }
            case 3 -> { // Adaptive Engine
                out.add(toggleEntry("adaptive.enabled", "Adaptive Engine Enabled", null));
                out.add(toggleEntry("adaptive.persistLearning", "Persist Learning State", null));
                out.add(toggleEntry("adaptive.allowExploration", "Allow UCB Exploration", null));
                out.add(decimalEntry("adaptive.maxQualityBudgetOverride", "Quality Budget Override", 0.25, -1.0, 2.0));
                out.add(decimalEntry("adaptive.tailLatencyWeightOverride", "Tail Latency Weight Override", 0.25, -1.0, 2.0));
                out.add(toggleEntry("adaptive.allowDiagnosticThrottling", "Allow Diagnostic Throttling", null));
                out.add(entry("actions.resetLearning", "Reset Learned State",
                        "Explicitly reset persisted adaptive learning estimates (requires confirmation).",
                        y -> button(y, Component.literal("Reset Learning (Confirmed Action)"),
                                "Clear learned adaptive estimates immediately after confirmation.", this::confirmLearningReset)));

                out.add(toggleEntry("adaptive.allowAmbientParticles", "Allow Adaptive Particles", null));
                out.add(intEntry("adaptive.minimumAmbientParticleBudget", "Min Adaptive Particle Budget", 32, 0, 4096));
                out.add(toggleEntry("adaptive.allowEntityDistance", "Allow Adaptive Entity Distance", null));
                out.add(decimalEntry("adaptive.minimumEntityDistance", "Min Adaptive Entity Scale", 0.05, 0.25, 1.00));
                out.add(toggleEntry("adaptive.allowCloudDistance", "Allow Adaptive Cloud Distance", null));
                out.add(intEntry("adaptive.minimumCloudChunks", "Min Adaptive Cloud Chunks", 2, 1, 32));
                out.add(toggleEntry("adaptive.allowSectionDistance", "Allow Adaptive Section Distance", null));
                out.add(decimalEntry("adaptive.minimumSectionScale", "Min Adaptive Section Scale", 0.05, 0.50, 1.00));
                out.add(toggleEntry("adaptive.allowEntityShadows", "Allow Adaptive Entity Shadows", null));
                out.add(toggleEntry("adaptive.allowBlockEntityDistance", "Allow Adaptive Block Entity Dist", null));
                out.add(decimalEntry("adaptive.minimumBlockEntityScale", "Min Adaptive Block Entity Scale", 0.05, 0.25, 1.00));
                out.add(toggleEntry("adaptive.allowTextureAnimations", "Allow Adaptive Texture Anim", null));
                out.add(intEntry("adaptive.maxTextureAnimationInterval", "Max Texture Anim Interval", 1, 1, 8));
                out.add(toggleEntry("adaptive.allowAmbientTicks", "Allow Adaptive Ambient Ticks", null));
                out.add(decimalEntry("adaptive.minimumAmbientTickScale", "Min Adaptive Ambient Tick Scale", 0.05, 0.25, 1.00));

                out.add(toggleEntry("protected.particleBudget", "Lock Particle Budget", null));
                out.add(toggleEntry("protected.entityDistance", "Lock Entity Distance", null));
                out.add(toggleEntry("protected.cloudDistance", "Lock Cloud Distance", null));
                out.add(toggleEntry("protected.sectionDistance", "Lock Section Distance", null));
                out.add(toggleEntry("protected.entityShadows", "Lock Entity Shadows", null));
                out.add(toggleEntry("protected.blockEntityDistance", "Lock Block Entity Distance", null));
                out.add(toggleEntry("protected.textureAnimations", "Lock Texture Animations", null));
                out.add(toggleEntry("protected.ambientTicks", "Lock Ambient Ticks", null));
            }
            case 4 -> { // Extras & Performance HUD
                out.add(entry("extras.hudMode", "HUD Display Mode",
                        "Cycle Performance HUD mode: MINIMAL, DETAILED, or ADVANCED.",
                        y -> button(y, Component.literal("HUD Mode: " + PerformanceHudConfig.Mode.parse(getString("extras.hudMode")).label()
                                        + formatStateTag("extras.hudMode", false)),
                                "Cycle Performance HUD display mode (Minimal, Detailed, Advanced).", () -> {
                                    if (session == null) return;
                                    PerformanceHudConfig.Mode next = PerformanceHudConfig.Mode.parse(session.getString("extras.hudMode")).next();
                                    session.set("extras.hudMode", next.name());
                                })));
                out.add(entry("extras.hudPosition", "HUD Position",
                        "Cycle HUD screen corner: TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT.",
                        y -> button(y, Component.literal("HUD Position: " + PerformanceHudConfig.Position.parse(getString("extras.hudPosition")).label()
                                        + formatStateTag("extras.hudPosition", false)),
                                "Cycle Performance HUD screen corner.", () -> {
                                    if (session == null) return;
                                    PerformanceHudConfig.Position next = PerformanceHudConfig.Position.parse(session.getString("extras.hudPosition")).next();
                                    session.set("extras.hudPosition", next.name());
                                })));
                out.add(intEntry("extras.hudOffsetX", "HUD Horizontal Offset", 4, 0, 512));
                out.add(intEntry("extras.hudOffsetY", "HUD Vertical Offset", 4, 0, 512));
                out.add(decimalEntry("extras.hudScale", "HUD Scale", 0.10, 0.50, 2.00));
                out.add(entry("extras.hudTextColor", "HUD Text Color",
                        "Cycle Performance HUD base text color (#RRGGBB).",
                        y -> button(y, Component.literal("HUD Color: " + getString("extras.hudTextColor")
                                        + formatStateTag("extras.hudTextColor", false)),
                                "Cycle Performance HUD base text color.", () -> {
                                    if (session == null) return;
                                    session.set("extras.hudTextColor", PerformanceHudConfig.nextPresetHexColor(session.getString("extras.hudTextColor")));
                                })));
                out.add(toggleEntry("extras.hudDynamicColor", "HUD Dynamic FPS Color", null));
                out.add(toggleEntry("extras.hudBackgroundVisible", "HUD Background", null));
                out.add(decimalEntry("extras.hudBackgroundOpacity", "HUD Background Opacity", 0.05, 0.00, 0.95));
                out.add(toggleEntry("extras.hudTextShadow", "HUD Text Shadow", null));
                out.add(toggleEntry("extras.hudShowAverageFps", "HUD Show Average FPS", null));
                out.add(toggleEntry("extras.hudShowOnePercentLow", "HUD Show 1% Low FPS", null));
                out.add(toggleEntry("extras.hudShowPointOnePercentLow", "HUD Show 0.1% Low FPS", null));
                out.add(toggleEntry("extras.hudShowFrameTime", "HUD Show Frame Time", null));
                out.add(toggleEntry("extras.hudShowPercentiles", "HUD Show P95/P99", null));
                out.add(toggleEntry("extras.hudShowAdaptiveStatus", "HUD Show Adaptive Status", null));
                out.add(toggleEntry("extras.hudShowOptimizations", "HUD Show Optimization Count", null));
                out.add(toggleEntry("extras.hudGraphVisible", "HUD Frame-Time Graph", null));
                out.add(intEntry("extras.hudGraphLength", "HUD Graph Length", 30, 30, 240));
                out.add(intEntry("extras.hudUpdateIntervalMs", "HUD Update Interval (ms; minimum 500)", 50, 50, 2000));
                out.add(intEntry("extras.hudSampleWindowSize", "HUD Sampling Window", 60, 60, 1000));
                out.add(toggleEntry("extras.hudHideOnF3", "HUD Hide on F3", null));
                out.add(toggleEntry("extras.hudHideOnF1", "HUD Hide on F1", null));
                out.add(entry("extras.hudDisplayMetrics", "HUD Display Metrics", null,
                        y -> button(y, Component.literal("HUD Metrics: " + DisplayOptions.HudDisplayMetrics.parse(getString("extras.hudDisplayMetrics")).label()
                                        + formatStateTag("extras.hudDisplayMetrics", false)),
                                "Show RAM/GPU metrics in Performance HUD.", () -> {
                                    if (session == null) return;
                                    var vals = DisplayOptions.HudDisplayMetrics.values();
                                    var cur = DisplayOptions.HudDisplayMetrics.parse(session.getString("extras.hudDisplayMetrics"));
                                    session.set("extras.hudDisplayMetrics", vals[(cur.ordinal() + 1) % vals.length].name());
                                })));
                out.add(entry("extras.hudTextGravity", "HUD Text Gravity", null,
                        y -> button(y, Component.literal("Text Gravity: " + DisplayOptions.HudTextGravity.parse(getString("extras.hudTextGravity")).label()
                                        + formatStateTag("extras.hudTextGravity", false)),
                                "Horizontal alignment of HUD lines.", () -> {
                                    if (session == null) return;
                                    var vals = DisplayOptions.HudTextGravity.values();
                                    var cur = DisplayOptions.HudTextGravity.parse(session.getString("extras.hudTextGravity"));
                                    session.set("extras.hudTextGravity", vals[(cur.ordinal() + 1) % vals.length].name());
                                })));
                out.add(intEntry("extras.hudTextMargin", "HUD Text Margin", 2, 0, 64));
                out.add(toggleEntry("extras.hudTextShadowBox", "HUD Text Shadow Box", null));
                out.add(toggleEntry("extras.hudShowMemory", "HUD Show Memory", null));
                out.add(toggleEntry("extras.hudShowGpu", "HUD Show GPU", null));
                out.add(toggleEntry("extras.hudShowProfile", "HUD Show Profile", null));
                out.add(toggleEntry("extras.hudUse15SecondWindow", "HUD Time-based Rolling Stats", null));
                out.add(intEntry("extras.hudRollingWindowSeconds", "HUD Rolling Window (s)", 5, 1, 60));
                out.add(entry("extras.fullscreenMode", "Fullscreen Mode", null,
                        y -> button(y, Component.literal("Display Mode: " + DisplayOptions.FullscreenMode.parse(getString("extras.fullscreenMode")).label()
                                        + formatStateTag("extras.fullscreenMode", false)),
                                "Windowed, Borderless Fullscreen, or Exclusive Fullscreen.", () -> {
                                    if (session == null) return;
                                    var vals = DisplayOptions.FullscreenMode.values();
                                    var cur = DisplayOptions.FullscreenMode.parse(session.getString("extras.fullscreenMode"));
                                    session.set("extras.fullscreenMode", vals[(cur.ordinal() + 1) % vals.length].name());
                                })));
                out.add(entry("extras.borderlessAttachModeF11", "F11 Borderless Mode", null,
                        y -> button(y, Component.literal("F11 Mode: " + DisplayOptions.BorderlessAttachMode.parse(getString("extras.borderlessAttachModeF11")).label()
                                        + formatStateTag("extras.borderlessAttachModeF11", false)),
                                "F11 key behavior: Off, Attach, or Replace.", () -> {
                                    if (session == null) return;
                                    var vals = DisplayOptions.BorderlessAttachMode.values();
                                    var cur = DisplayOptions.BorderlessAttachMode.parse(session.getString("extras.borderlessAttachModeF11"));
                                    session.set("extras.borderlessAttachModeF11", vals[(cur.ordinal() + 1) % vals.length].name());
                                })));
                out.add(toggleEntry("extras.fogEnabled", "Global Terrain Fog", null));
                out.add(toggleEntry("extras.overworldFogEnabled", "Overworld Fog", null));
                out.add(toggleEntry("extras.netherFogEnabled", "Nether Fog", null));
                out.add(toggleEntry("extras.endFogEnabled", "End Fog", null));
                out.add(intEntry("extras.cloudHeight", "Cloud Height", 16, 0, 512));
                out.add(toggleEntry("extras.fontShadowsEnabled", "Global Font Shadows", null));
                out.add(toggleEntry("extras.fastLanguageReload", "Fast Language Reload", null));
                out.add(entry("actions.restoreHudDefaults", "Restore HUD Defaults",
                        "Stage default values for all Performance HUD settings (requires Apply).",
                        y -> button(y, Component.literal("Restore HUD Defaults (staged)"),
                                "Stage default values for all Performance HUD settings.", this::stageHudDefaults)));
                out.add(toggleEntry("extras.weatherParticlesEnabled", "Weather Particles", null));
                out.add(toggleEntry("extras.smokeParticlesEnabled", "Smoke Particles", null));
                out.add(toggleEntry("extras.explosionParticlesEnabled", "Explosion Particles", null));
                out.add(toggleEntry("extras.potionParticlesEnabled", "Potion & Spell Particles", null));
                out.add(toggleEntry("extras.fireworkParticlesEnabled", "Firework Particles", null));
                out.add(toggleEntry("extras.portalParticlesEnabled", "Portal Particles", null));
                out.add(intEntry("extras.particleDistanceCap", "Particle Distance Cap", 8, 0, 128));
                out.add(toggleEntry("extras.entityShadowsEnabled", "Entity Shadows", null));
                out.add(toggleEntry("extras.textureAnimationsEnabled", "Texture Animations", null));
                out.add(toggleEntry("extras.ambientParticlesEnabled", "Ambient Block Particles", null));
                out.add(intEntry("extras.cloudDistanceChunks", "Cloud Distance Cap (Chunks)", 2, 0, 32));
                out.add(toggleEntry("extras.zoomEnabled", "Compilium Zoom", null));
                out.add(decimalEntry("extras.zoomFactor", "Zoom Magnification", 0.50, 1.50, 12.00));
                out.add(toggleEntry("extras.showCoordinates", "Show Coordinates (XYZ)", null));
                out.add(toggleEntry("extras.showClock", "Show In-Game Clock", null));
            }
            case 5 -> { // True Darkness
                out.add(entry("darkness.mode", "Darkness Mode", null,
                        y -> button(y, Component.literal("Darkness Mode: " + TrueDarknessEngine.Mode.parse(getString("darkness.mode")).label()
                                        + formatStateTag("darkness.mode", false)),
                                "Cycle True Darkness intensity.", () -> {
                                    if (session == null) return;
                                    var vals = TrueDarknessEngine.Mode.values();
                                    var cur = TrueDarknessEngine.Mode.parse(session.getString("darkness.mode"));
                                    session.set("darkness.mode", vals[(cur.ordinal() + 1) % vals.length].name());
                                })));
                out.add(toggleEntry("darkness.enableOnOverworld", "Enable on Overworld", null));
                out.add(toggleEntry("darkness.enableOnNether", "Enable on Nether", null));
                out.add(intEntry("darkness.netherFogBrightness", "Nether Fog Brightness (%)", 10, 0, 100));
                out.add(toggleEntry("darkness.enableOnEnd", "Enable on End", null));
                out.add(intEntry("darkness.endFogBrightness", "End Fog Brightness (%)", 10, 0, 100));
                out.add(toggleEntry("darkness.enableOnSkyless", "Enable on Skyless Dimensions", null));
                out.add(toggleEntry("darkness.enableInOtherDimensions", "Enable in Other Dimensions", null));
                out.add(toggleEntry("darkness.blockLightOnly", "Block Light Only", null));
                out.add(toggleEntry("darkness.useMoonPhases", "Use Moon Phases", null));
                out.add(intEntry("darkness.newMoonBrightness", "New Moon Brightness (%)", 5, 0, 100));
                out.add(intEntry("darkness.fullMoonBrightness", "Full Moon Brightness (%)", 5, 0, 100));
            }
            case 6 -> { // Entity Culling
                out.add(toggleEntry("culling.useMaxEntityDistance", "Use Max Entity Distance", null));
                out.add(intEntry("culling.entityMaxDistanceHorizontal", "Entity Max Distance (Horiz)", 8, 16, 256));
                out.add(intEntry("culling.entityMaxDistanceVertical", "Entity Max Distance (Vert)", 8, 16, 256));
                out.add(toggleEntry("culling.useMaxBlockEntityDistance", "Use Max Block Entity Distance", null));
                out.add(intEntry("culling.blockEntityMaxDistanceHorizontal", "BE Max Distance (Horiz)", 8, 16, 256));
                out.add(intEntry("culling.blockEntityMaxDistanceVertical", "BE Max Distance (Vert)", 8, 16, 256));
            }
            default -> { // Diagnostics
                out.add(toggleEntry("general.developmentDiagnostics", "Frame-Time Diagnostics", null));
                out.add(toggleEntry("general.overlay", "Full Diagnostics Overlay", null));
                out.add(entry("actions.exportDiagnostics", "Export Diagnostics JSON",
                        "Write current frame-time and adaptive telemetry snapshot to JSON.",
                        y -> button(y, Component.literal("Export Diagnostics JSON"),
                                "Export current diagnostics snapshot asynchronously.", CompiliumClient::exportDiagnosticsJsonAsync)));
            }
        }
    }

    private ControlEntry entry(String key, String label, String help, ControlBuilder builder) {
        CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
        boolean restart = def != null && def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RESTART_REQUIRED;
        String desc = help != null ? help : (def != null ? def.description() : label);
        return new ControlEntry(key, label + " " + key + " " + desc, desc, restart, builder);
    }

    private ControlEntry toggleEntry(String key, String label, String help) {
        CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
        boolean restart = def != null && def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RESTART_REQUIRED;
        String desc = help != null ? help : (def != null ? def.description() : label);
        return new ControlEntry(key, label + " " + key + " " + desc, desc, restart, y -> {
            boolean val = getBoolean(key);
            String tag = formatStateTag(key, restart);
            button(y, Component.literal(label + ": " + (val ? "ON" : "OFF") + tag), desc, () -> {
                if (session != null) session.set(key, !val);
            });
        });
    }

    private ControlEntry intEntry(String key, String label, int step, int min, int max) {
        CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
        boolean restart = def != null && def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RESTART_REQUIRED;
        String desc = def != null ? def.description() : label;
        return new ControlEntry(key, label + " " + key + " " + desc, desc, restart, y -> {
            int val = getInt(key);
            String tag = formatStateTag(key, restart);
            button(y, Component.literal(label + ": " + val + tag), desc, () -> {
                if (session == null) return;
                int next = val >= max ? min : Math.min(max, val + step);
                session.set(key, next);
            });
        });
    }

    private ControlEntry decimalEntry(String key, String label, double step, double min, double max) {
        CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
        boolean restart = def != null && def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RESTART_REQUIRED;
        String desc = def != null ? def.description() : label;
        return new ControlEntry(key, label + " " + key + " " + desc, desc, restart, y -> {
            double val = getDouble(key);
            String formatted = String.format(Locale.ROOT, "%.2f", val);
            String tag = formatStateTag(key, restart);
            button(y, Component.literal(label + ": " + formatted + tag), desc, () -> {
                if (session == null) return;
                double next = val >= max - 1e-4 ? min : Math.min(max, Math.round((val + step) * 100.0) / 100.0);
                session.set(key, next);
            });
        });
    }

    private String formatStateTag(String key, boolean restartRequired) {
        StringBuilder sb = new StringBuilder();
        if (restartRequired) sb.append(" [Restart]");
        if (session != null && session.dirtyKeys().contains(key)) sb.append(" *");
        if (configService.pendingRestartKeys().contains(key)) sb.append(" (Pending)");
        return sb.toString();
    }

    private boolean getBoolean(String key) {
        return session != null ? session.getBoolean(key) : configService.committed().getBoolean(key);
    }

    private int getInt(String key) {
        return session != null ? session.getInt(key) : configService.committed().getInt(key);
    }

    private double getDouble(String key) {
        return session != null ? session.getDouble(key) : configService.committed().getDouble(key);
    }

    private String getString(String key) {
        return session != null ? session.getString(key) : configService.committed().getString(key);
    }

    private int getListSize(String key) {
        List<String> list = session != null ? session.getStringList(key) : configService.committed().getStringList(key);
        return list == null ? 0 : list.size();
    }

    private void button(int y, Component label, String help, Runnable action) {
        Button control = Button.builder(label, b -> {
            action.run();
            rebuild();
        }).bounds(x, y, rowWidth, 20).tooltip(Tooltip.create(Component.literal(help))).build();
        control.active = session != null && !conflictDetected;
        addRenderableWidget(control);
    }

    private Component profileLabel() {
        String profName = session != null ? session.getString("general.profile") : configService.committed().performanceProfile();
        PerformanceProfile profile = PerformanceProfile.fromNameOrTarget(profName, getInt("adaptive.targetFps"));
        return Component.literal("Profile: " + profile.name() + formatStateTag("general.profile", false));
    }

    private void changeCategory(int delta) {
        category = Math.floorMod(category + delta, CATEGORY_LABELS.length);
        page = 0;
        rebuild();
    }

    private void rebuild() {
        boolean searchFocused = searchBox != null && searchBox.isFocused();
        int cursor = searchFocused ? searchBox.getCursorPosition() : 0;
        clearWidgets();
        init();
        if (searchFocused) {
            setFocused(searchBox);
            searchBox.setCursorPosition(Math.min(cursor, searchBox.getValue().length()));
        }
    }

    private void reopenSession() {
        if (session != null) {
            try { session.cancel(); } catch (IllegalStateException ignored) { }
        }
        conflictDetected = false;
        if (!configService.recoveryRequired()) {
            session = configService.beginEdit();
            status = "Reloaded latest committed configuration";
            statusColor = 0x55FF55;
        } else {
            session = null;
            status = "Config recovery required; restart or repair settings file.";
            statusColor = 0xFF5555;
        }
        rebuild();
    }

    private void confirmLearningReset() {
        if (minecraft != null) {
            minecraft.setScreen(new ConfirmScreen(confirmed -> {
                if (confirmed) {
                    CompiliumClient.resetLearning();
                    status = "Learned adaptive state reset";
                    statusColor = 0x55FF55;
                }
                minecraft.setScreen(this);
            }, text("confirm_learning"), text("confirm_learning_detail")));
        }
    }

    private void stageHudDefaults() {
        if (session == null) return;
        for (CompiliumConfigSchema.SettingDefinition def : CompiliumConfigSchema.definitions()) {
            if ("extras.fpsOverlayEnabled".equals(def.key()) || def.key().startsWith("extras.hud")) {
                session.set(def.key(), def.defaultValue());
            }
        }
        status = "Performance HUD defaults staged; select Apply to persist";
        statusColor = 0xFFDD77;
    }

    private void confirmDefaults() {
        if (minecraft != null) {
            minecraft.setScreen(new ConfirmScreen(confirmed -> {
                if (confirmed && session != null) {
                    session.stageDefaults();
                    status = "Defaults staged; select Apply to persist";
                    statusColor = 0xFFDD77;
                }
                minecraft.setScreen(this);
            }, text("confirm_defaults"), text("confirm_defaults_detail")));
        }
    }

    private void applyChanges() {
        if (session == null || !session.isDirty()) {
            status = "No changes to apply";
            statusColor = 0xAAAAAA;
            rebuild();
            return;
        }
        try {
            CompiliumConfigService.CommitResult result = session.apply();
            session = configService.beginEdit();
            if (!result.pendingRestartKeys().isEmpty()) {
                status = "Saved (rev " + result.revision() + "); restart required for " + result.pendingRestartKeys().size() + " setting(s)";
                statusColor = 0xFFDD77;
            } else {
                status = "Saved and applied (rev " + result.revision() + ")";
                statusColor = 0x55FF55;
            }
        } catch (CompiliumConfigSchema.ValidationException validation) {
            status = "Validation failed: " + validation.getMessage();
            statusColor = 0xFF5555;
        } catch (ConfigTransactions.ConflictException conflict) {
            conflictDetected = true;
            status = "External or concurrent modification detected; click Reload Session";
            statusColor = 0xFF5555;
        } catch (ConfigTransactions.ApplyException applyEx) {
            status = "Runtime apply failed (" + (applyEx.recoveryRequired() ? "recovery required" : "rolled back; changes kept pending") + ")";
            statusColor = 0xFF5555;
            if (applyEx.recoveryRequired()) {
                session = null;
            }
        } catch (IOException ioEx) {
            status = "Save failed (previous config preserved): " + ioEx.getMessage();
            statusColor = 0xFF5555;
        }
        rebuild();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        List<ControlEntry> entries = visibleEntries();
        int pages = Math.max(1, (entries.size() + rows - 1) / rows);
        if (pages > 1) {
            page = delta < 0 ? (page + 1) % pages : Math.floorMod(page - 1, pages);
            rebuild();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        if (session != null) {
            try { session.cancel(); } catch (IllegalStateException ignored) { }
        }
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        boolean dirty = session != null && session.isDirty();
        graphics.drawCenteredString(font, Component.literal("Compilium Settings (rev " + configService.committed().revision() + ")" + (dirty ? " *" : "")), width / 2, 5, 0xFFFFFF);
        List<ControlEntry> entries = visibleEntries();
        int pages = Math.max(1, (entries.size() + rows - 1) / rows);
        String catLabel = searchQuery.isBlank() ? CATEGORY_LABELS[category] : "Search (" + entries.size() + " matches)";
        graphics.drawCenteredString(font, Component.literal(catLabel + " — Page " + (page + 1) + "/" + pages), width / 2, 18, 0xAAAAAA);

        Set<String> pendingRestart = configService.pendingRestartKeys();
        if (!status.isEmpty()) {
            graphics.drawCenteredString(font, Component.literal(status), width / 2, height - 58, statusColor);
        } else if (!pendingRestart.isEmpty()) {
            graphics.drawCenteredString(font, Component.literal("Pending restart for: " + String.join(", ", pendingRestart)), width / 2, height - 58, 0xFFDD77);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        if (searchQuery.isBlank()) {
            renderInfoPanels(graphics);
        }
        if (category == 4 && session != null && getBoolean("extras.fpsOverlayEnabled")) {
            CompiliumConfigSnapshot previewSnap = CompiliumConfigSnapshot.validated(
                    session.base().schemaVersion(),
                    session.base().revision(),
                    stagedValuesMap(),
                    session.base().unknownFields()
            );
            DiagnosticOverlay.renderPreview(graphics, font, previewSnap, width, height);
        }
    }

    private java.util.Map<String, Object> stagedValuesMap() {
        java.util.Map<String, Object> map = new java.util.LinkedHashMap<>(session.base().asMap());
        for (String key : session.dirtyKeys()) {
            map.put(key, session.get(key));
        }
        return map;
    }

    private void renderInfoPanels(GuiGraphics g) {
        if (category == 0) {
            PerformanceProfile p = PerformanceProfile.fromNameOrTarget(getString("general.profile"), getInt("adaptive.targetFps"));
            CompiliumConfigSnapshot eff = configService.effective();
            CompiliumConfigSnapshot com = configService.committed();
            int y = rowY + rows * 22 + 4;
            drawLines(g, y, List.of(
                    String.format(Locale.ROOT, "Profile: %s | Quality reductions: %s", p.name(), p.allowsAdaptiveQualityReductions() ? "Allowed" : "Disabled"),
                    String.format(Locale.ROOT, "Committed rev=%d | Effective rev=%d | Pending restart=%d",
                            com.revision(), eff.revision(), configService.pendingRestartKeys().size())
            ));
        } else if (category == 7) {
            var snap = CompiliumClient.diagnosticSnapshot();
            double[] data = CompiliumClient.frameTimes().snapshot();
            String frameStats = data.length >= 2
                    ? formatFrameSummary(FrameTimeStatistics.summarize(data, data.length))
                    : "Frame stats: awaiting samples (enable Frame diagnostics)";
            List<String> lines = new ArrayList<>();
            lines.add(frameStats);
            lines.add(String.format(Locale.ROOT, "Target: %d FPS | State: %s | Forecast: %s (%.1f ms, %.0f%%)",
                    snap.targetFps(), snap.controllerState(), snap.forecastModel(), snap.predictedMs(), snap.forecastConfidence() * 100.0));
            lines.add("Active actions: " + (snap.activeActions().isEmpty() ? "none" : String.join(", ", snap.activeActions())));
            lines.add("Effective: " + snap.effectiveValuesSummary());
            lines.add("Restrictions: " + snap.restrictionSummary());
            if (snap.overhead() != null) {
                lines.add(String.format(Locale.ROOT, "CAIE overhead: %.2f us/tick | Skipped buckets=%d",
                        snap.overhead().emaTickMicros(), ParticleRenderOptimizer.emptyBucketsSkipped()));
            }
            if (!CompiliumClient.lastExportPath().isEmpty()) {
                lines.add("Last export: " + CompiliumClient.lastExportPath());
            }
            drawLines(g, rowY + rows * 22 + 4, lines);
        }
    }

    private static String formatFrameSummary(FrameTimeStatistics.Summary s) {
        String p95 = Double.isFinite(s.p95Ms()) ? String.format(Locale.ROOT, "%.2f ms", s.p95Ms()) : "--";
        String p99 = Double.isFinite(s.p99Ms()) ? String.format(Locale.ROOT, "%.2f ms", s.p99Ms()) : "--";
        return String.format(Locale.ROOT, "Average FPS: %.1f | mean %.2f ms | P95 %s | P99 %s",
                s.averageFps(), s.meanMs(), p95, p99);
    }

    private void drawLines(GuiGraphics g, int startY, List<String> lines) {
        int y = startY;
        for (String s : lines) {
            g.drawString(font, s, x, y, 0xDDDDDD);
            y += 11;
        }
    }

    private static Component text(String key) {
        return Component.translatable(PREFIX + key);
    }
}
