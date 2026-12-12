package com.soumyajit.compilium.client;

import com.soumyajit.compilium.compatibility.FeatureCompatibilityRegistry;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import com.soumyajit.compilium.config.CompiliumConfig;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import com.soumyajit.compilium.integration.embeddium.EmbeddiumIntegration;
import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.ParticleRenderOptimizer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Client-only performance intelligence dashboard covering all optimization, adaptive, profile, compatibility, and diagnostic surfaces. */
public final class CompiliumConfigScreen extends Screen {
    private static final String PREFIX = "compilium.settings.";
    private static final String[] CATEGORIES = {
            "general", "optimization", "adaptive", "rendering",
            "profiles", "compatibility", "diagnostics", "advanced"
    };
    private final Screen parent;
    private int category;
    private int page;
    private int x, rowWidth, rowY, rows;

    public CompiliumConfigScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rowWidth = Math.max(80, Math.min(340, width - 20));
        x = (width - rowWidth) / 2;
        rowY = 38;
        rows = Math.max(1, Math.min(7, (height - 108) / 22));
        int count = itemCount();
        int pages = Math.max(1, (count + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        for (int i = page * rows; i < Math.min(count, (page + 1) * rows); i++) {
            addItem(i, rowY + (i - page * rows) * 22);
        }
        int bottom = height - 46;
        int quarter = (rowWidth - 12) / 4;
        addRenderableWidget(Button.builder(text("previous_category"), b -> changeCategory(-1))
                .bounds(x, bottom, quarter, 20).build());
        addRenderableWidget(Button.builder(text("previous_page"), b -> { page = Math.floorMod(page - 1, pages); rebuild(); })
                .bounds(x + quarter + 4, bottom, quarter, 20).build());
        addRenderableWidget(Button.builder(text("next_page"), b -> { page = (page + 1) % pages; rebuild(); })
                .bounds(x + 2 * (quarter + 4), bottom, quarter, 20).build());
        addRenderableWidget(Button.builder(text("next_category"), b -> changeCategory(1))
                .bounds(x + 3 * (quarter + 4), bottom, quarter, 20).build());
        addRenderableWidget(Button.builder(text("done"), b -> onClose()).bounds(x, height - 23, rowWidth, 20).build());
    }

    private int itemCount() {
        return switch (category) {
            case 0 -> 4;  // General
            case 1 -> 8;  // Core Optimizations
            case 2 -> 13; // Adaptive Intelligence and protected settings
            case 3 -> 27; // Rendering controls, entity categories, exemptions, and adaptive permissions
            case 4 -> 2;  // Performance Profiles (+ live profile summary drawn below)
            case 5 -> 0;  // Compatibility (read-only capability & registry panel)
            case 6 -> 3;  // Diagnostics (+ live telemetry & export)
            default -> 2; // Advanced Settings
        };
    }

    private void addItem(int item, int y) {
        switch (category) {
            case 0 -> {
                switch (item) {
                    case 0 -> number(y, "target", "target_help", CompiliumConfig.TARGET_FPS, 5, 20, 240);
                    case 1 -> toggle(y, "frame_diagnostics", "frame_diagnostics_help", CompiliumConfig.DEVELOPMENT_DIAGNOSTICS);
                    case 2 -> toggle(y, "overlay", "overlay_help", CompiliumConfig.OVERLAY_ENABLED);
                    case 3 -> button(y, text("reset_settings"), "reset_settings_help", this::confirmDefaults);
                }
            }
            case 1 -> {
                switch (item) {
                    case 0 -> toggle(y, "skip_empty_particles", "skip_empty_particles_help", CompiliumConfig.SKIP_EMPTY_PARTICLE_BUCKETS);
                    case 1 -> toggle(y, "particle_provider_cache", "particle_provider_cache_help", CompiliumConfig.PARTICLE_PROVIDER_CACHE);
                    case 2 -> toggle(y, "entity_culling_no_alloc", "entity_culling_no_alloc_help", CompiliumConfig.ENTITY_CULLING_NO_ALLOC);
                    case 3 -> toggle(y, "be_distance_no_alloc", "be_distance_no_alloc_help", CompiliumConfig.BLOCK_ENTITY_DISTANCE_NO_ALLOC);
                    case 4 -> toggle(y, "font_width_cache", "font_width_cache_help", CompiliumConfig.FONT_WIDTH_CACHE);
                    case 5 -> toggle(y, "string_splitter_no_alloc", "string_splitter_no_alloc_help", CompiliumConfig.STRING_SPLITTER_WIDTH_NO_ALLOC);
                    case 6 -> toggle(y, "string_splitter_ext_no_alloc", "string_splitter_ext_no_alloc_help", CompiliumConfig.STRING_SPLITTER_EXTENDED_NO_ALLOC);
                    case 7 -> toggle(y, "entity_nametag_no_alloc", "entity_nametag_no_alloc_help", CompiliumConfig.ENTITY_NAME_TAG_NO_ALLOC);
                }
            }
            case 2 -> {
                switch (item) {
                    case 0 -> toggle(y, "adaptive", "adaptive_help", CompiliumConfig.ADAPTIVE_ENABLED);
                    case 1 -> toggle(y, "persistence", "persistence_help", CompiliumConfig.PERSIST_LEARNING);
                    case 2 -> toggle(y, "allow_exploration", "allow_exploration_help", CompiliumConfig.ALLOW_EXPLORATION);
                    case 3 -> toggle(y, "throttling", "throttling_help", CompiliumConfig.ALLOW_DIAGNOSTIC_THROTTLING);
                    case 4 -> button(y, text("reset_learning"), "reset_learning_help", this::confirmLearningReset);
                    case 5 -> toggle(y, "protect_particle_budget", "protect_help", CompiliumConfig.PROTECT_PARTICLE_BUDGET);
                    case 6 -> toggle(y, "protect_entity_distance", "protect_help", CompiliumConfig.PROTECT_ENTITY_DISTANCE);
                    case 7 -> toggle(y, "protect_cloud_distance", "protect_help", CompiliumConfig.PROTECT_CLOUD_DISTANCE);
                    case 8 -> toggle(y, "protect_section_distance", "protect_help", CompiliumConfig.PROTECT_SECTION_DISTANCE);
                    case 9 -> toggle(y, "protect_entity_shadows", "protect_help", CompiliumConfig.PROTECT_ENTITY_SHADOWS);
                    case 10 -> toggle(y, "protect_block_entity_distance", "protect_help", CompiliumConfig.PROTECT_BLOCK_ENTITY_DISTANCE);
                    case 11 -> toggle(y, "protect_texture_animations", "protect_help", CompiliumConfig.PROTECT_TEXTURE_ANIMATIONS);
                    case 12 -> toggle(y, "protect_ambient_ticks", "protect_help", CompiliumConfig.PROTECT_AMBIENT_TICKS);
                }
            }
            case 3 -> {
                switch (item) {
                    case 0 -> toggle(y, "allow_particles", "allow_particles_help", CompiliumConfig.ALLOW_ADAPTIVE_PARTICLES);
                    case 1 -> number(y, "minimum", "minimum_help", CompiliumConfig.MIN_ADAPTIVE_PARTICLE_BUDGET, 32, 0, 4096);
                    case 2 -> toggle(y, "allow_entity_distance", "allow_entity_distance_help", CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_DISTANCE);
                    case 3 -> decimal(y, "min_entity_distance", "min_entity_distance_help", CompiliumConfig.MIN_ADAPTIVE_ENTITY_DISTANCE, 0.05, 0.25, 1.00);
                    case 4 -> toggle(y, "allow_cloud_distance", "allow_cloud_distance_help", CompiliumConfig.ALLOW_ADAPTIVE_CLOUD_DISTANCE);
                    case 5 -> number(y, "min_cloud_chunks", "min_cloud_chunks_help", CompiliumConfig.MIN_ADAPTIVE_CLOUD_CHUNKS, 2, 1, 32);
                    case 6 -> toggle(y, "allow_section_distance", "allow_section_distance_help", CompiliumConfig.ALLOW_ADAPTIVE_SECTION_DISTANCE);
                    case 7 -> decimal(y, "min_section_scale", "min_section_scale_help", CompiliumConfig.MIN_ADAPTIVE_SECTION_SCALE, 0.05, 0.50, 1.00);
                    case 8 -> toggle(y, "allow_entity_shadows", "allow_entity_shadows_help", CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_SHADOWS);
                    case 9 -> toggle(y, "allow_be_distance", "allow_be_distance_help", CompiliumConfig.ALLOW_ADAPTIVE_BLOCK_ENTITY_DISTANCE);
                    case 10 -> decimal(y, "min_be_distance", "min_be_distance_help", CompiliumConfig.MIN_ADAPTIVE_BLOCK_ENTITY_SCALE, 0.05, 0.25, 1.00);
                    case 11 -> toggle(y, "allow_tex_anim", "allow_tex_anim_help", CompiliumConfig.ALLOW_ADAPTIVE_TEXTURE_ANIMATIONS);
                    case 12 -> number(y, "max_tex_interval", "max_tex_interval_help", CompiliumConfig.MAX_ADAPTIVE_TEXTURE_INTERVAL, 1, 1, 8);
                    case 13 -> toggle(y, "allow_ambient_ticks", "allow_ambient_ticks_help", CompiliumConfig.ALLOW_ADAPTIVE_AMBIENT_TICKS);
                    case 14 -> decimal(y, "min_ambient_tick_scale", "min_ambient_tick_scale_help", CompiliumConfig.MIN_ADAPTIVE_AMBIENT_TICK_SCALE, 0.05, 0.25, 1.00);
                    case 15 -> toggle(y, "particle_limit", "particle_limit_help", CompiliumConfig.COSMETIC_PARTICLE_LIMIT);
                    case 16 -> number(y, "budget", "budget_help", CompiliumConfig.COSMETIC_PARTICLE_BUDGET, 32, 0, 4096);
                    case 17 -> decimal(y, "entity_render_scale", "entity_render_scale_help", CompiliumConfig.ENTITY_RENDER_SCALE, 0.05, 0.25, 1.00);
                    case 18 -> decimal(y, "hostile_entity_scale", "hostile_entity_scale_help", CompiliumConfig.HOSTILE_ENTITY_RENDER_SCALE, 0.05, 0.25, 1.00);
                    case 19 -> decimal(y, "passive_entity_scale", "passive_entity_scale_help", CompiliumConfig.PASSIVE_ENTITY_RENDER_SCALE, 0.05, 0.25, 1.00);
                    case 20 -> decimal(y, "ambient_entity_scale", "ambient_entity_scale_help", CompiliumConfig.AMBIENT_ENTITY_RENDER_SCALE, 0.05, 0.25, 1.00);
                    case 21 -> decimal(y, "projectile_entity_scale", "projectile_entity_scale_help", CompiliumConfig.PROJECTILE_ENTITY_RENDER_SCALE, 0.05, 0.25, 1.00);
                    case 22 -> decimal(y, "item_entity_scale", "item_entity_scale_help", CompiliumConfig.ITEM_ENTITY_RENDER_SCALE, 0.05, 0.25, 1.00);
                    case 23 -> decimal(y, "misc_entity_scale", "misc_entity_scale_help", CompiliumConfig.MISC_ENTITY_RENDER_SCALE, 0.05, 0.25, 1.00);
                    case 24 -> button(y, text("entity_exemptions"), "entity_exemptions_help", () -> {
                        if (minecraft != null) {
                            minecraft.setScreen(new CompiliumExemptionScreen(
                                    this, text("entity_exemptions_title"),
                                    CompiliumConfig.ENTITY_DISTANCE_EXEMPTIONS,
                                    list -> {
                                        EntityDistanceOptimizer.setExemptions(list);
                                        CompiliumClient.refreshFromScreen();
                                    },
                                    EntityDistanceOptimizer::isValidExemptionSyntax));
                        }
                    });
                    case 25 -> number(y, "block_entity_cap", "block_entity_cap_help", CompiliumConfig.BLOCK_ENTITY_RENDER_CAP, 16, 0, 256);
                    case 26 -> button(y, text("block_entity_exemptions"), "block_entity_exemptions_help", () -> {
                        if (minecraft != null) {
                            minecraft.setScreen(new CompiliumExemptionScreen(
                                    this, text("block_entity_exemptions_title"),
                                    CompiliumConfig.BLOCK_ENTITY_DISTANCE_EXEMPTIONS,
                                    list -> {
                                        BlockEntityDistanceOptimizer.setExemptions(list);
                                        CompiliumClient.refreshFromScreen();
                                    },
                                    BlockEntityDistanceOptimizer::isValidExemptionSyntax));
                        }
                    });
                }
            }
            case 4 -> {
                switch (item) {
                    case 0 -> button(y, profileLabel(), "profile_help", () -> {
                        PerformanceProfile current = PerformanceProfile.fromNameOrTarget(
                                CompiliumConfig.PERFORMANCE_PROFILE.get(), CompiliumConfig.TARGET_FPS.get());
                        PerformanceProfile next = current.nextPreset();
                        CompiliumConfig.PERFORMANCE_PROFILE.set(next.name());
                        CompiliumConfig.PERFORMANCE_PROFILE.save();
                        if (next.targetFps() > 0) {
                            setInt(CompiliumConfig.TARGET_FPS, next.targetFps());
                        } else {
                            CompiliumClient.refreshFromScreen();
                        }
                    });
                    case 1 -> targetFpsButton(y);
                }
            }
            case 6 -> {
                switch (item) {
                    case 0 -> toggle(y, "overlay", "overlay_help", CompiliumConfig.OVERLAY_ENABLED);
                    case 1 -> toggle(y, "frame_diagnostics", "frame_diagnostics_help", CompiliumConfig.DEVELOPMENT_DIAGNOSTICS);
                    case 2 -> button(y, text("export_diagnostics"), "export_diagnostics_help", CompiliumClient::exportDiagnosticsJsonAsync);
                }
            }
            default -> {
                switch (item) {
                    case 0 -> button(y, text("reset_learning"), "reset_learning_help", this::confirmLearningReset);
                    case 1 -> button(y, text("reset_settings"), "reset_settings_help", this::confirmDefaults);
                }
            }
        }
    }

    private void button(int y, Component label, String help, Runnable action) {
        addRenderableWidget(Button.builder(label, b -> { action.run(); rebuild(); })
                .bounds(x, y, rowWidth, 20).tooltip(Tooltip.create(text(help))).build());
    }

    private void toggle(int y, String key, String help, ForgeConfigSpec.BooleanValue value) {
        button(y, Component.translatable(PREFIX + "boolean", text(key), text(value.get() ? "on" : "off")), help, () -> {
            value.set(!value.get());
            value.save();
            CompiliumClient.refreshFromScreen();
        });
    }

    private void number(int y, String key, String help, ForgeConfigSpec.IntValue value, int step, int min, int max) {
        button(y, Component.translatable(PREFIX + "number", text(key), value.get()), help, () -> {
            int current = value.get();
            setInt(value, current >= max ? min : Math.min(max, current + step));
        });
    }

    private void decimal(int y, String key, String help, ForgeConfigSpec.DoubleValue value, double step, double min, double max) {
        String formatted = String.format(Locale.ROOT, "%.2f", value.get());
        button(y, Component.translatable(PREFIX + "number", text(key), formatted), help, () -> {
            double current = value.get();
            double next = current >= max - 1e-4 ? min : Math.min(max, Math.round((current + step) * 100.0) / 100.0);
            value.set(next);
            value.save();
            CompiliumClient.refreshFromScreen();
        });
    }

    private void targetFpsButton(int y) {
        button(y, Component.translatable(PREFIX + "number", text("target"), CompiliumConfig.TARGET_FPS.get()), "target_help", () -> {
            int current = CompiliumConfig.TARGET_FPS.get();
            int next = current >= 240 ? 20 : Math.min(240, current + 5);
            PerformanceProfile matched = PerformanceProfile.forTarget(next);
            CompiliumConfig.PERFORMANCE_PROFILE.set(matched.name());
            CompiliumConfig.PERFORMANCE_PROFILE.save();
            setInt(CompiliumConfig.TARGET_FPS, next);
        });
    }

    private static void setInt(ForgeConfigSpec.IntValue value, int next) {
        value.set(next);
        value.save();
        CompiliumClient.refreshFromScreen();
    }

    private Component profileLabel() {
        PerformanceProfile profile = PerformanceProfile.fromNameOrTarget(
                CompiliumConfig.PERFORMANCE_PROFILE.get(), CompiliumConfig.TARGET_FPS.get());
        return Component.translatable(PREFIX + "profile_value", text("profile." + profile.name().toLowerCase(Locale.ROOT)));
    }

    private void changeCategory(int delta) {
        category = Math.floorMod(category + delta, CATEGORIES.length);
        page = 0;
        rebuild();
    }

    private void rebuild() { clearWidgets(); init(); }

    private void confirmLearningReset() {
        if (minecraft != null) minecraft.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) CompiliumClient.resetLearning();
            minecraft.setScreen(this);
        }, text("confirm_learning"), text("confirm_learning_detail")));
    }

    private void confirmDefaults() {
        if (minecraft != null) minecraft.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) resetDefaults();
            minecraft.setScreen(this);
        }, text("confirm_defaults"), text("confirm_defaults_detail")));
    }

    private static void resetDefaults() {
        reset(CompiliumConfig.DEVELOPMENT_DIAGNOSTICS);
        reset(CompiliumConfig.ADAPTIVE_ENABLED);
        reset(CompiliumConfig.ALLOW_EXPLORATION);
        reset(CompiliumConfig.PROTECT_PARTICLE_BUDGET);
        reset(CompiliumConfig.PROTECT_ENTITY_DISTANCE);
        reset(CompiliumConfig.PROTECT_CLOUD_DISTANCE);
        reset(CompiliumConfig.PROTECT_SECTION_DISTANCE);
        reset(CompiliumConfig.PROTECT_ENTITY_SHADOWS);
        reset(CompiliumConfig.PROTECT_BLOCK_ENTITY_DISTANCE);
        reset(CompiliumConfig.PROTECT_TEXTURE_ANIMATIONS);
        reset(CompiliumConfig.PROTECT_AMBIENT_TICKS);
        reset(CompiliumConfig.ALLOW_DIAGNOSTIC_THROTTLING);
        reset(CompiliumConfig.PERSIST_LEARNING);
        reset(CompiliumConfig.COSMETIC_PARTICLE_LIMIT);
        reset(CompiliumConfig.SKIP_EMPTY_PARTICLE_BUCKETS);
        reset(CompiliumConfig.PARTICLE_PROVIDER_CACHE);
        reset(CompiliumConfig.ENTITY_CULLING_NO_ALLOC);
        reset(CompiliumConfig.BLOCK_ENTITY_DISTANCE_NO_ALLOC);
        reset(CompiliumConfig.FONT_WIDTH_CACHE);
        reset(CompiliumConfig.STRING_SPLITTER_WIDTH_NO_ALLOC);
        reset(CompiliumConfig.STRING_SPLITTER_EXTENDED_NO_ALLOC);
        reset(CompiliumConfig.ENTITY_NAME_TAG_NO_ALLOC);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_PARTICLES);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_DISTANCE);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_CLOUD_DISTANCE);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_SECTION_DISTANCE);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_SHADOWS);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_BLOCK_ENTITY_DISTANCE);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_TEXTURE_ANIMATIONS);
        reset(CompiliumConfig.ALLOW_ADAPTIVE_AMBIENT_TICKS);
        reset(CompiliumConfig.OVERLAY_ENABLED);
        reset(CompiliumConfig.TARGET_FPS);
        reset(CompiliumConfig.COSMETIC_PARTICLE_BUDGET);
        reset(CompiliumConfig.BLOCK_ENTITY_RENDER_CAP);
        CompiliumConfig.BLOCK_ENTITY_DISTANCE_EXEMPTIONS.set(CompiliumConfig.BLOCK_ENTITY_DISTANCE_EXEMPTIONS.getDefault());
        CompiliumConfig.BLOCK_ENTITY_DISTANCE_EXEMPTIONS.save();
        CompiliumConfig.ENTITY_DISTANCE_EXEMPTIONS.set(CompiliumConfig.ENTITY_DISTANCE_EXEMPTIONS.getDefault());
        CompiliumConfig.ENTITY_DISTANCE_EXEMPTIONS.save();
        reset(CompiliumConfig.MIN_ADAPTIVE_PARTICLE_BUDGET);
        reset(CompiliumConfig.MIN_ADAPTIVE_CLOUD_CHUNKS);
        reset(CompiliumConfig.MAX_ADAPTIVE_TEXTURE_INTERVAL);
        resetD(CompiliumConfig.MIN_ADAPTIVE_ENTITY_DISTANCE);
        resetD(CompiliumConfig.ENTITY_RENDER_SCALE);
        resetD(CompiliumConfig.HOSTILE_ENTITY_RENDER_SCALE);
        resetD(CompiliumConfig.PASSIVE_ENTITY_RENDER_SCALE);
        resetD(CompiliumConfig.AMBIENT_ENTITY_RENDER_SCALE);
        resetD(CompiliumConfig.PROJECTILE_ENTITY_RENDER_SCALE);
        resetD(CompiliumConfig.ITEM_ENTITY_RENDER_SCALE);
        resetD(CompiliumConfig.MISC_ENTITY_RENDER_SCALE);
        resetD(CompiliumConfig.MIN_ADAPTIVE_SECTION_SCALE);
        resetD(CompiliumConfig.MIN_ADAPTIVE_BLOCK_ENTITY_SCALE);
        resetD(CompiliumConfig.MIN_ADAPTIVE_AMBIENT_TICK_SCALE);
        resetD(CompiliumConfig.MAX_QUALITY_BUDGET_OVERRIDE);
        resetD(CompiliumConfig.TAIL_LATENCY_WEIGHT_OVERRIDE);
        CompiliumConfig.PERFORMANCE_PROFILE.set(CompiliumConfig.PERFORMANCE_PROFILE.getDefault());
        CompiliumConfig.PERFORMANCE_PROFILE.save();
        CompiliumClient.refreshFromScreen();
    }

    private static void reset(ForgeConfigSpec.BooleanValue value) { value.set(value.getDefault()); value.save(); }
    private static void reset(ForgeConfigSpec.IntValue value) { value.set(value.getDefault()); value.save(); }
    private static void resetD(ForgeConfigSpec.DoubleValue value) { value.set(value.getDefault()); value.save(); }
    private static Component text(String key) { return Component.translatable(PREFIX + key); }

    @Override
    public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, 5, 0xffffff);
        graphics.drawCenteredString(font, Component.translatable(PREFIX + "category_page",
                text("category." + CATEGORIES[category]), page + 1,
                Math.max(1, (itemCount() + rows - 1) / rows)), width / 2, 21, 0xaaaaaa);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderInfoPanels(graphics);
    }

    private void renderInfoPanels(GuiGraphics g) {
        if (category == 4) {
            PerformanceProfile p = PerformanceProfile.fromNameOrTarget(
                    CompiliumConfig.PERFORMANCE_PROFILE.get(), CompiliumConfig.TARGET_FPS.get());
            int y = rowY + 52;
            drawLines(g, y, List.of(
                    String.format(Locale.ROOT, "Profile: %s | Quality reductions: %s", p.name(), p.allowsAdaptiveQualityReductions() ? "Allowed (explicitly)" : "Disabled"),
                    String.format(Locale.ROOT, "Quality budget: %.2f | Exploration: %.2f | Tail weight: %.2f", p.maxQualityBudget(), p.explorationWeight(), p.tailLatencyWeight()),
                    String.format(Locale.ROOT, "Motion tolerance: %.2f | Min windows: %d | Cooldown: %ds", p.maxMotionIntensity(), p.requiredWindows(), p.cooldownSeconds())
            ));
        } else if (category == 5) {
            var snap = CompiliumClient.diagnosticSnapshot();
            var env = snap.environment();
            var caps = EmbeddiumIntegration.capabilities();
            var statuses = CompiliumClient.featureStatuses();
            long restrictedCount = statuses.stream().filter(s -> s.configured() && !s.effective()).count();
            List<String> lines = new ArrayList<>();
            lines.add("Embeddium: " + (env.embeddiumLoaded() ? ModCompatibility.embeddiumVersion() : "Missing")
                    + " | Cloud API: " + caps.cloudDistanceApi()
                    + " | Section Filter API: " + caps.sectionDistanceFilterApi());
            lines.add("Oculus: " + env.oculusState().name()
                    + " | ModernFix: " + env.modernFixLoaded()
                    + " | FerriteCore: " + env.ferriteCoreLoaded()
                    + " | ImmediatelyFast: " + env.immediatelyFastLoaded());
            lines.add("EntityCulling: " + env.entityCullingLoaded()
                    + " | EMF: " + env.emfLoaded()
                    + " | SodiumExtras: " + env.sodiumExtrasLoaded()
                    + " | Chloride: " + env.chlorideLoaded());
            lines.add("Registry features: " + statuses.size() + " tracked | Restricted/suspended: " + restrictedCount);
            lines.add("Restrictions: " + snap.restrictionSummary());
            for (FeatureCompatibilityRegistry.FeatureStatus st : statuses) {
                if (!"permitted".equals(st.disableReason()) && !"not enabled by user".equals(st.disableReason())) {
                    lines.add(" - " + st.id() + ": " + st.disableReason() + (st.restartRequired() ? " [restart]" : ""));
                    if (lines.size() >= 10) break;
                }
            }
            lines.add("Hardware: " + snap.hardwareSummary());
            drawLines(g, rowY, lines);
        } else if (category == 6) {
            var snap = CompiliumClient.diagnosticSnapshot();
            double[] data = CompiliumClient.frameTimes().snapshot();
            String frameStats = data.length >= 2
                    ? formatFrameSummary(FrameTimeStatistics.summarize(data, data.length))
                    : "Frame stats: awaiting samples (enable Frame diagnostics)";
            List<String> lines = new ArrayList<>();
            lines.add(frameStats);
            lines.add(String.format(Locale.ROOT, "Target: %d FPS | State: %s | Forecast: %s (%.1f ms, %.0f%% conf)",
                    snap.targetFps(), snap.controllerState(), snap.forecastModel(), snap.predictedMs(), snap.forecastConfidence() * 100.0));
            lines.add(String.format(Locale.ROOT, "Quality budget: %.2f / %.2f | Safety: %s",
                    snap.qualityBudgetUsed(), snap.maxQualityBudget(), snap.safetyTripped() ? "TRIPPED (" + snap.safetyReason() + ")" : "OK"));
            lines.add("Workload: " + snap.workloadClassification());
            lines.add("Active actions: " + (snap.activeActions().isEmpty() ? "none" : String.join(", ", snap.activeActions())));
            lines.add("Effective: " + snap.effectiveValuesSummary());
            lines.add(String.format(Locale.ROOT, "Obs valid/rejected: %d / %d | Last decision: %s",
                    snap.validObservations(), snap.rejectedObservations(), snap.lastDecision()));
            lines.add("Last rollback: " + snap.lastRollback());
            if (snap.overhead() != null) {
                lines.add(String.format(Locale.ROOT, "CAIE overhead: %.2f us/tick (ticks=%d) | Skipped buckets=%d",
                        snap.overhead().emaTickMicros(), snap.overhead().tickCount(),
                        ParticleRenderOptimizer.emptyBucketsSkipped()));
            }
            if (!CompiliumClient.lastExportPath().isEmpty()) {
                lines.add("Last export: " + CompiliumClient.lastExportPath());
            }
            drawLines(g, rowY + 72, lines);
        }
    }

    private static String formatFrameSummary(FrameTimeStatistics.Summary s) {
        return String.format(Locale.ROOT, "FPS: %.1f | mean %.2f ms | P95 %.2f | P99 %.2f",
                1000.0 / s.meanMs(), s.meanMs(), s.p95Ms(), s.p99Ms());
    }

    private void drawLines(GuiGraphics g, int startY, List<String> lines) {
        int y = startY;
        for (String s : lines) {
            g.drawString(font, s, x, y, 0xdddddd);
            y += 12;
        }
    }
}
