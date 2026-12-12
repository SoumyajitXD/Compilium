package com.soumyajit.compilium.client;

import com.soumyajit.compilium.Compilium;
import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.AdaptiveEngine;
import com.soumyajit.compilium.caie.CaieOverheadTracker;
import com.soumyajit.compilium.caie.HardwareCapabilityProfile;
import com.soumyajit.compilium.caie.LearningPersistence;
import com.soumyajit.compilium.compatibility.FeatureCompatibilityRegistry;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import com.soumyajit.compilium.config.CompiliumConfig;
import com.soumyajit.compilium.config.ConfigMigration;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.diagnostics.FrameTimeRecorder;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import com.soumyajit.compilium.integration.embeddium.EmbeddiumIntegration;
import com.soumyajit.compilium.optimization.AmbientTickBudget;
import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.BoundedTaskScheduler;
import com.soumyajit.compilium.optimization.EntityCullingOptimizer;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityNameTagOptimizer;
import com.soumyajit.compilium.optimization.EntityShadowOptimizer;
import com.soumyajit.compilium.optimization.FontWidthCache;
import com.soumyajit.compilium.optimization.FontWidthCacheRegistry;
import com.soumyajit.compilium.optimization.ParticleProviderOptimizer;
import com.soumyajit.compilium.optimization.ParticleRenderOptimizer;
import com.soumyajit.compilium.optimization.TextWidthOptimizer;
import com.soumyajit.compilium.optimization.TextureAnimationThrottler;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Loaded only on the physical client; it is deliberately absent from dedicated-server paths. */
public final class CompiliumClient {
    private static boolean bootstrapped;
    private static volatile boolean configReady;
    private static volatile boolean developmentDiagnosticsEnabled;
    private static volatile boolean adaptiveEnabled;
    private static volatile boolean allowDiagnosticThrottling;
    private static volatile int configuredBlockEntityCap;
    private static volatile int targetFps = 60;
    private static volatile String activeProfileName = "BALANCED";
    private static volatile ModCompatibility.OculusState lastOculusState = ModCompatibility.OculusState.ABSENT;
    private static boolean recordingFrames;
    private static FrameTimeRecorder frameTimes;
    private static AdaptiveEngine adaptiveEngine;
    private static DiagnosticAdaptiveRuntime adaptiveRuntime;
    private static int runtimeTargetFps;
    private static String runtimeProfileName = "BALANCED";
    private static LearningPersistence persistence;
    private static Map<String, AdaptiveController.Estimate> learning = Map.of();
    private static boolean learningLoaded, resetPending, storageFailed;
    private static volatile boolean persistLearning;
    private static long lastSave;
    private static final BoundedTaskScheduler maintenanceScheduler = new BoundedTaskScheduler(
            16, ex -> Compilium.LOGGER.warn("Compilium maintenance task failed: {}", ex.toString()));
    private static volatile String lastExportPath = "";

    private CompiliumClient() { }

    public static void bootstrap() {
        if (bootstrapped) return;
        bootstrapped = true;
        if (configReady) refreshRuntimeGates();
        EmbeddiumIntegration.initialize();
        MinecraftForge.EVENT_BUS.addListener(CompiliumClient::onRenderTick);
        MinecraftForge.EVENT_BUS.addListener(DiagnosticOverlay::onOverlay);
        MinecraftForge.EVENT_BUS.addListener(CompiliumClient::onShutdown);
        MinecraftForge.EVENT_BUS.addListener(CompiliumVideoSettingsAccess::onScreenInit);
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> new CompiliumConfigScreen(parent)));
        Compilium.LOGGER.info("Compilium client bootstrap complete.");
    }

    private static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START && configReady) {
            // Keep shader detection timely while avoiding full snapshots when idle.
            if (!ModCompatibility.needsRenderTickSnapshot(lastOculusState,
                    ModCompatibility.detectCurrentOculusState(), configuredBlockEntityCap)) return;
            var env = captureEnvironment();
            boolean shaderChanged = env.shaderStateChanged();
            lastOculusState = env.oculusState();
            if (shaderChanged) {
                refreshRuntimeGates(env);
            } else if (configuredBlockEntityCap > 0) {
                boolean beCapAllowed = FeatureCompatibilityRegistry.evaluate(
                        "block_entity_distance_manual", true, true, false, true, true, env.oculusState(), env).effective();
                BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(configuredBlockEntityCap, beCapAllowed);
            }
        }
        if (event.phase == TickEvent.Phase.END) {
            // Retain and retry a failed reversal even when diagnostics have just
            // been disabled. Never replace the runtime while it owns a mutation.
            if (adaptiveRuntime != null && adaptiveRuntime.requiresRecovery()) {
                adaptiveRuntime.stop(System.nanoTime());
                if (adaptiveRuntime.requiresRecovery()) return;
            }
            if (configReady && developmentDiagnosticsEnabled) {
                if (frameTimes == null) {
                    frameTimes = new FrameTimeRecorder(240);
                }
                if (adaptiveEngine == null) adaptiveEngine = new AdaptiveEngine();
                long now = System.nanoTime();
                double intervalMs = frameTimes.recordNanos(now);
                if (adaptiveEnabled && anyAdaptiveAuthorized()) {
                    if (persistLearning && persistence == null) {
                        if (adaptiveRuntime != null) {
                            adaptiveRuntime.stop(now);
                            if (adaptiveRuntime.requiresRecovery()) return;
                            adaptiveRuntime = null;
                        }
                        persistence = new LearningPersistence(FMLPaths.CONFIGDIR.get().resolve("compilium-learning.dat"), fingerprint(),
                                ex -> Compilium.LOGGER.warn("Compilium learning storage failed: {}", ex.toString()));
                        learningLoaded = false;
                    }
                    if (persistence != null && !learningLoaded && persistence.loaded().isDone()) {
                        if (persistence.loaded().isCompletedExceptionally()) {
                            // An I/O failure is not evidence of an empty model; never overwrite it implicitly.
                            storageFailed = true;
                        } else learning = persistence.loaded().join();
                        learningLoaded = true;
                        if (resetPending) {
                            learning = Map.of();
                            persistence.save(learning);
                            storageFailed = false;
                            resetPending = false;
                        }
                    }
                    if (persistence != null && !learningLoaded) {
                        adaptiveEngine.observeFrame(intervalMs);
                        recordingFrames = true;
                        return;
                    }
                    if (adaptiveRuntime == null || runtimeTargetFps != targetFps || !runtimeProfileName.equals(activeProfileName)) {
                        if (adaptiveRuntime != null) {
                            adaptiveRuntime.stop(now);
                            learning = adaptiveRuntime.snapshot();
                            if (adaptiveRuntime.requiresRecovery()) return;
                        }
                        runtimeTargetFps = targetFps;
                        runtimeProfileName = activeProfileName;
                        PerformanceProfile profile = PerformanceProfile.fromNameOrTarget(activeProfileName, targetFps);
                        adaptiveRuntime = new DiagnosticAdaptiveRuntime(adaptiveEngine, targetFps, profile);
                        adaptiveRuntime.restore(learning);
                    }
                    adaptiveRuntime.frame(intervalMs, now, allowDiagnosticThrottling);
                    if (persistence != null && learningLoaded && persistLearning && now - lastSave >= TimeUnit.SECONDS.toNanos(30)) {
                        saveLearning(); lastSave = now;
                    }
                } else {
                    if (adaptiveRuntime != null) { adaptiveRuntime.stop(now); learning = adaptiveRuntime.snapshot(); saveLearning();
                        if (!adaptiveRuntime.requiresRecovery()) adaptiveRuntime = null; }
                    adaptiveEngine.observeFrame(intervalMs);
                }
                recordingFrames = true;
            } else if (recordingFrames) {
                if (adaptiveRuntime != null) { adaptiveRuntime.stop(System.nanoTime()); learning = adaptiveRuntime.snapshot(); saveLearning();
                    if (!adaptiveRuntime.requiresRecovery()) adaptiveRuntime = null; }
                if (frameTimes != null) {
                    frameTimes.reset();
                }
                if (adaptiveEngine != null) adaptiveEngine.resetObservations();
                recordingFrames = false;
            }
        }
    }

    private static boolean anyAdaptiveAuthorized() {
        return allowDiagnosticThrottling
                || CosmeticParticleSettings.adaptiveAuthorized
                || CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_DISTANCE.get()
                || CompiliumConfig.ALLOW_ADAPTIVE_CLOUD_DISTANCE.get()
                || CompiliumConfig.ALLOW_ADAPTIVE_SECTION_DISTANCE.get()
                || CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_SHADOWS.get()
                || CompiliumConfig.ALLOW_ADAPTIVE_BLOCK_ENTITY_DISTANCE.get()
                || CompiliumConfig.ALLOW_ADAPTIVE_TEXTURE_ANIMATIONS.get()
                || CompiliumConfig.ALLOW_ADAPTIVE_AMBIENT_TICKS.get();
    }

    public static FrameTimeRecorder frameTimes() {
        if (frameTimes == null) {
            frameTimes = new FrameTimeRecorder(240);
        }
        return frameTimes;
    }

    /** Experimental frame-cadence prediction; NaN means no observations exist. */
    public static double predictedFrameMs() {
        return adaptiveEngine == null ? Double.NaN : adaptiveEngine.predictedFrameMs();
    }

    /** Snapshot used for diagnostics inspection; never queried on a render hot path. */
    public static List<String> activeModuleIds() {
        List<String> active = new ArrayList<>(8);
        if (developmentDiagnosticsEnabled) active.add("frame-time-diagnostics");
        if (adaptiveRuntime != null) {
            active.add("caie: " + adaptiveRuntime.state());
            active.add("workload: " + adaptiveRuntime.classification());
        }
        return active;
    }

    /** Live diagnostic summary for the intelligence dashboard screen. */
    public static DiagnosticSnapshot diagnosticSnapshot() {
        DiagnosticAdaptiveRuntime rt = adaptiveRuntime;
        ModCompatibility.EnvironmentSnapshot env = captureEnvironment();
        ModCompatibility.OculusState oculus = env.oculusState();
        lastOculusState = oculus;
        if (rt == null) {
            var forecast = adaptiveEngine == null ? null : adaptiveEngine.forecastDetails();
            HardwareCapabilityProfile hw = HardwareCapabilityProfile.capture(null, oculus == ModCompatibility.OculusState.SHADERS_ENABLED);
            return new DiagnosticSnapshot(
                    false, targetFps, activeProfileName, "INACTIVE", "UNKNOWN (0%)",
                    forecast == null ? "NONE" : forecast.model().name(),
                    forecast == null ? Double.NaN : forecast.millis(),
                    0.0, List.of(), 0, 0, "Adaptive controller inactive", "none",
                    null, env, 0.0, 0.0, false, "none",
                    hw.toFingerprintBucket(), ModCompatibility.activeRestrictionSummary(oculus),
                    effectiveValuesSummary()
            );
        }
        var forecast = adaptiveEngine.forecastDetails();
        HardwareCapabilityProfile hw = rt.hardwareProfile() != null
                ? rt.hardwareProfile()
                : HardwareCapabilityProfile.capture(null, oculus == ModCompatibility.OculusState.SHADERS_ENABLED);
        return new DiagnosticSnapshot(
                true,
                targetFps,
                activeProfileName,
                rt.controllerStateName(),
                rt.classification(),
                forecast.model().name(),
                forecast.millis(),
                adaptiveEngine.forecastConfidence(),
                rt.activeActionIds(),
                rt.validObservations(),
                rt.rejectedObservations(),
                rt.lastDecisionExplanation(),
                rt.lastRollbackReason(),
                rt.overheadSnapshot(),
                env,
                rt.qualityBudgetUsed(),
                rt.maxQualityBudget(),
                rt.safetyTripped(),
                rt.safetyReason(),
                hw.toFingerprintBucket(),
                ModCompatibility.activeRestrictionSummary(oculus),
                effectiveValuesSummary()
        );
    }

    private static String effectiveValuesSummary() {
        return String.format(java.util.Locale.ROOT,
                "entityDist=%.2f (adaptive=%.2f) | beDistScale=%.2f | beCap=%d (configured=%d) | texInt=%d | ambTick=%.2f | shadows=%s",
                EntityDistanceOptimizer.effectiveScale(), EntityDistanceOptimizer.distanceScale(),
                BlockEntityDistanceOptimizer.distanceScale(),
                BlockEntityDistanceOptimizer.manualDistanceCap(), configuredBlockEntityCap,
                TextureAnimationThrottler.getInterval(),
                AmbientTickBudget.getScale(),
                EntityShadowOptimizer.isTemporarilyDisabled() ? "OFF(temp)" : "ON");
    }

    public static String lastExportPath() { return lastExportPath; }

    /** Schedules an asynchronous diagnostic JSON export via {@link BoundedTaskScheduler}. */
    public static void exportDiagnosticsJsonAsync() {
        DiagnosticSnapshot snap = diagnosticSnapshot();
        String version = ModList.get().getModContainerById(Compilium.MOD_ID)
                .map(c -> c.getModInfo().getVersion().toString()).orElse("unknown");
        double[] frames = frameTimes != null ? frameTimes.snapshot() : new double[0];
        maintenanceScheduler.submit(
                BoundedTaskScheduler.Priority.NORMAL,
                "diagnostic-export",
                () -> writeDiagnosticsJson(snap, frames, version)
        );
    }

    private static void writeDiagnosticsJson(DiagnosticSnapshot snap, double[] frames, String version) {
        try {
            java.nio.file.Path dir = FMLPaths.GAMEDIR.get().resolve("compilium-diagnostics");
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Path out = dir.resolve("compilium-diagnostics-" + System.currentTimeMillis() + ".json");
            StringBuilder sb = new StringBuilder(1024);
            sb.append("{\n");
            sb.append("  \"version\": \"").append(version).append("\",\n");
            sb.append("  \"profile\": \"").append(snap.profileName()).append("\",\n");
            sb.append("  \"targetFps\": ").append(snap.targetFps()).append(",\n");
            sb.append("  \"controllerState\": \"").append(snap.controllerState()).append("\",\n");
            sb.append("  \"workload\": \"").append(snap.workloadClassification().replace("\"", "'")).append("\",\n");
            sb.append("  \"forecastModel\": \"").append(snap.forecastModel()).append("\",\n");
            sb.append("  \"predictedMs\": ").append(Double.isFinite(snap.predictedMs()) ? snap.predictedMs() : 0.0).append(",\n");
            sb.append("  \"qualityBudgetUsed\": ").append(snap.qualityBudgetUsed()).append(",\n");
            sb.append("  \"maxQualityBudget\": ").append(snap.maxQualityBudget()).append(",\n");
            sb.append("  \"safetyTripped\": ").append(snap.safetyTripped()).append(",\n");
            sb.append("  \"hardware\": \"").append(snap.hardwareSummary()).append("\",\n");
            sb.append("  \"restrictions\": \"").append(snap.restrictionSummary()).append("\",\n");
            sb.append("  \"effectiveValues\": \"").append(snap.effectiveValuesSummary()).append("\",\n");
            if (frames.length >= 2) {
                FrameTimeStatistics.Summary s = FrameTimeStatistics.summarize(frames, frames.length);
                sb.append("  \"frameStats\": { \"meanMs\": ").append(s.meanMs())
                  .append(", \"p95Ms\": ").append(s.p95Ms())
                  .append(", \"p99Ms\": ").append(s.p99Ms()).append(", \"samples\": ").append(frames.length).append(" },\n");
            }
            sb.append("  \"activeActions\": ").append(snap.activeActions().stream().map(a -> "\"" + a + "\"").toList()).append("\n");
            sb.append("}\n");
            java.nio.file.Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
            lastExportPath = out.toString();
            Compilium.LOGGER.info("Exported Compilium diagnostics to {}", out);
        } catch (Exception ex) {
            Compilium.LOGGER.warn("Failed to export Compilium diagnostics: {}", ex.toString());
        }
    }

    public record DiagnosticSnapshot(
            boolean adaptiveActive,
            int targetFps,
            String profileName,
            String controllerState,
            String workloadClassification,
            String forecastModel,
            double predictedMs,
            double forecastConfidence,
            List<String> activeActions,
            long validObservations,
            long rejectedObservations,
            String lastDecision,
            String lastRollback,
            CaieOverheadTracker.Snapshot overhead,
            ModCompatibility.EnvironmentSnapshot environment,
            double qualityBudgetUsed,
            double maxQualityBudget,
            boolean safetyTripped,
            String safetyReason,
            String hardwareSummary,
            String restrictionSummary,
            String effectiveValuesSummary
    ) { }

    private static void saveLearning() {
        if (adaptiveRuntime != null) learning = adaptiveRuntime.snapshot();
        if (persistence != null && learningLoaded && persistLearning && !storageFailed && !persistence.isSaved(learning)) {
            persistence.save(learning);
        }
    }

    public static void resetLearning() {
        if (persistence == null) {
            persistence = new LearningPersistence(FMLPaths.CONFIGDIR.get().resolve("compilium-learning.dat"), fingerprint(),
                    ex -> Compilium.LOGGER.warn("Compilium learning storage failed: {}", ex.toString()));
            learningLoaded = false;
        }
        persistence.markReset();
        if (!learningLoaded) {
            resetPending = true;
            LearningPersistence store = persistence;
            store.loaded().whenComplete((ignored, failure) -> store.save(Map.of()));
        }
        if (adaptiveRuntime != null) { adaptiveRuntime.stop(System.nanoTime()); adaptiveRuntime.resetLearning(); }
        learning = Map.of();
        if (persistence != null && learningLoaded) {
            persistence.save(learning);
            storageFailed = false;
        }
    }

    private static void onShutdown(GameShuttingDownEvent event) {
        if (adaptiveRuntime != null) adaptiveRuntime.stop(System.nanoTime());
        if (persistence != null && !learningLoaded) {
            try {
                persistence.loaded().get(1, TimeUnit.SECONDS);
            } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
                Compilium.LOGGER.warn("Compilium learning load did not complete: {}", ex.toString());
            }
        }
        saveLearning();
        if (persistence != null) {
            try { persistence.closeAsync().get(2, TimeUnit.SECONDS); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
                Compilium.LOGGER.warn("Compilium learning flush did not finish: {}", ex.toString());
            }
        }
        try { maintenanceScheduler.closeAsync().get(1, TimeUnit.SECONDS); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
        catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
            Compilium.LOGGER.warn("Compilium maintenance scheduler shutdown timed out: {}", ex.toString());
        }
    }

    private static String fingerprint() {
        String versions = ModList.get().getModContainerById("embeddium").map(c -> c.getModInfo().getVersion().toString()).orElse("missing")
                + ":" + ModList.get().getModContainerById("forge").map(c -> c.getModInfo().getVersion().toString()).orElse("missing");
        String context = versions + ":" + System.getProperty("os.arch", "unknown") + ":" + Runtime.getRuntime().availableProcessors()
                + ":" + (Runtime.getRuntime().maxMemory() / (256L * 1024 * 1024)) + ":oculus=" + ModList.get().isLoaded("oculus");
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(context.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256 unavailable", ex); }
    }

    public static void refreshFromScreen() {
        refreshRuntimeGates();
        if (configReady) {
            CosmeticParticleSettings.refresh();
            boolean cosmeticEffective = FeatureCompatibilityRegistry.evaluate(
                    "cosmetic_particle_limit",
                    CompiliumConfig.COSMETIC_PARTICLE_LIMIT.get(),
                    CompiliumConfig.COSMETIC_PARTICLE_LIMIT.get(),
                    false,
                    true,
                    true,
                    lastOculusState,
                    captureEnvironment()
            ).effective();
            CosmeticParticleSettings.enabled = cosmeticEffective;
        }
    }

    public static void onResourceReload() {
        FontWidthCacheRegistry.invalidateAll();
        if (adaptiveRuntime != null) {
            adaptiveRuntime.notifyResourceReload(System.nanoTime());
        }
        if (configReady) {
            refreshRuntimeGates();
        }
    }

    public static List<FeatureCompatibilityRegistry.FeatureStatus> featureStatuses() {
        ModCompatibility.EnvironmentSnapshot env = captureEnvironment();
        ModCompatibility.OculusState oculus = env.oculusState();
        EmbeddiumIntegration.Capabilities caps = EmbeddiumIntegration.capabilities();
        PerformanceProfile profile = PerformanceProfile.fromNameOrTarget(activeProfileName, targetFps);
        boolean qualityAllowed = profile.allowsAdaptiveQualityReductions();
        List<String> activeAdaptive = adaptiveRuntime != null ? adaptiveRuntime.activeActionIds() : List.of();
        List<FeatureCompatibilityRegistry.FeatureStatus> out = new ArrayList<>();
        for (var def : FeatureCompatibilityRegistry.allFeatures()) {
            String id = def.id();
            boolean configured = configReady && isFeatureConfigured(id);
            boolean protectedSetting = configReady && isFeatureProtected(id);
            boolean prereq = switch (id) {
                case "cloud_distance" -> caps.cloudDistanceApi();
                case "section_distance" -> caps.sectionDistanceFilterApi();
                case "diagnostics_overlay" -> developmentDiagnosticsEnabled;
                default -> true;
            };
            boolean active = def.adaptiveAction()
                    ? activeAdaptive.stream().anyMatch(a -> a.equals(id) || a.startsWith(id + "_"))
                    : configured && prereq;
            out.add(FeatureCompatibilityRegistry.evaluate(
                    id, configured, active, protectedSetting, qualityAllowed, prereq, oculus, env));
        }
        return List.copyOf(out);
    }

    private static boolean isFeatureConfigured(String id) {
        return switch (id) {
            case "skip_empty_particle_buckets" -> CompiliumConfig.SKIP_EMPTY_PARTICLE_BUCKETS.get();
            case "particle_provider_cache" -> CompiliumConfig.PARTICLE_PROVIDER_CACHE.get();
            case "entity_culling_no_alloc" -> CompiliumConfig.ENTITY_CULLING_NO_ALLOC.get();
            case "block_entity_distance_no_alloc" -> CompiliumConfig.BLOCK_ENTITY_DISTANCE_NO_ALLOC.get();
            case "font_width_cache" -> CompiliumConfig.FONT_WIDTH_CACHE.get();
            case "string_splitter_width_no_alloc" -> CompiliumConfig.STRING_SPLITTER_WIDTH_NO_ALLOC.get();
            case "string_splitter_extended_no_alloc" -> CompiliumConfig.STRING_SPLITTER_EXTENDED_NO_ALLOC.get();
            case "entity_name_tag_no_alloc" -> CompiliumConfig.ENTITY_NAME_TAG_NO_ALLOC.get();
            case "cosmetic_particle_limit" -> CompiliumConfig.COSMETIC_PARTICLE_LIMIT.get();
            case "entity_distance_manual" -> CompiliumConfig.ENTITY_RENDER_SCALE.get() < 0.999
                    || CompiliumConfig.HOSTILE_ENTITY_RENDER_SCALE.get() < 0.999
                    || CompiliumConfig.PASSIVE_ENTITY_RENDER_SCALE.get() < 0.999
                    || CompiliumConfig.AMBIENT_ENTITY_RENDER_SCALE.get() < 0.999
                    || CompiliumConfig.PROJECTILE_ENTITY_RENDER_SCALE.get() < 0.999
                    || CompiliumConfig.ITEM_ENTITY_RENDER_SCALE.get() < 0.999
                    || CompiliumConfig.MISC_ENTITY_RENDER_SCALE.get() < 0.999;
            case "block_entity_distance_manual" -> CompiliumConfig.BLOCK_ENTITY_RENDER_CAP.get() > 0;
            case "diagnostic_prediction_throttle" -> CompiliumConfig.ALLOW_DIAGNOSTIC_THROTTLING.get();
            case "particle_budget" -> CompiliumConfig.ALLOW_ADAPTIVE_PARTICLES.get();
            case "entity_distance" -> CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_DISTANCE.get();
            case "entity_shadows" -> CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_SHADOWS.get();
            case "cloud_distance" -> CompiliumConfig.ALLOW_ADAPTIVE_CLOUD_DISTANCE.get();
            case "section_distance" -> CompiliumConfig.ALLOW_ADAPTIVE_SECTION_DISTANCE.get();
            case "block_entity_distance" -> CompiliumConfig.ALLOW_ADAPTIVE_BLOCK_ENTITY_DISTANCE.get();
            case "texture_animations" -> CompiliumConfig.ALLOW_ADAPTIVE_TEXTURE_ANIMATIONS.get();
            case "ambient_ticks" -> CompiliumConfig.ALLOW_ADAPTIVE_AMBIENT_TICKS.get();
            case "diagnostics_overlay" -> CompiliumConfig.OVERLAY_ENABLED.get();
            default -> false;
        };
    }

    private static boolean isFeatureProtected(String id) {
        return switch (id) {
            case "particle_budget" -> CompiliumConfig.PROTECT_PARTICLE_BUDGET.get();
            case "entity_distance" -> CompiliumConfig.PROTECT_ENTITY_DISTANCE.get();
            case "entity_shadows" -> CompiliumConfig.PROTECT_ENTITY_SHADOWS.get();
            case "cloud_distance" -> CompiliumConfig.PROTECT_CLOUD_DISTANCE.get();
            case "section_distance" -> CompiliumConfig.PROTECT_SECTION_DISTANCE.get();
            case "block_entity_distance" -> CompiliumConfig.PROTECT_BLOCK_ENTITY_DISTANCE.get();
            case "texture_animations" -> CompiliumConfig.PROTECT_TEXTURE_ANIMATIONS.get();
            case "ambient_ticks" -> CompiliumConfig.PROTECT_AMBIENT_TICKS.get();
            default -> false;
        };
    }

    private static ModCompatibility.EnvironmentSnapshot captureEnvironment() {
        EmbeddiumIntegration.Capabilities caps = EmbeddiumIntegration.capabilities();
        return ModCompatibility.captureEnvironment(lastOculusState, caps.cloudDistanceApi(), caps.sectionDistanceFilterApi());
    }

    /** Config events are dispatched after Forge has attached the client config; defaults fail open before then. */
    public static void onConfigEvent(ModConfigEvent event) {
        CosmeticParticleSettings.onConfigEvent(event);
        if (event.getConfig().getType() != ModConfig.Type.CLIENT || event.getConfig().getSpec() != CompiliumConfig.SPEC) return;
        if (event instanceof ModConfigEvent.Unloading) {
            DiagnosticOverlay.disable();
            ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(false);
            ParticleProviderOptimizer.setEnabled(false);
            EntityCullingOptimizer.setEnabled(false);
            EntityDistanceOptimizer.resetAll();
            EntityDistanceOptimizer.setFeatureEnabled(false);
            EntityShadowOptimizer.reset();
            EntityNameTagOptimizer.setEnabled(false);
            BlockEntityDistanceOptimizer.setEnabled(false);
            BlockEntityDistanceOptimizer.resetDistanceScale();
            BlockEntityDistanceOptimizer.setManualDistanceCap(0);
            BlockEntityDistanceOptimizer.setExemptions(java.util.List.of());
            configuredBlockEntityCap = 0;
            TextureAnimationThrottler.reset();
            AmbientTickBudget.reset();
            FontWidthCacheRegistry.invalidateAll();
            FontWidthCache.setEnabled(false);
            TextWidthOptimizer.setEnabled(false);
            TextWidthOptimizer.setExtendedEnabled(false);
            configReady = false;
            developmentDiagnosticsEnabled = false;
            adaptiveEnabled = false;
            allowDiagnosticThrottling = false;
            return;
        }
        configReady = true;
        // Forge dispatches this event after spec correction. Do not stamp the
        // schema version here: that would falsely claim legacy data migrated.
        refreshRuntimeGates();
    }

    private static void refreshRuntimeGates() {
        ModCompatibility.EnvironmentSnapshot env = captureEnvironment();
        lastOculusState = env.oculusState();
        refreshRuntimeGates(env);
    }

    /** Config values are cached on their Forge config event, never read from a render hot path. */
    private static void refreshRuntimeGates(ModCompatibility.EnvironmentSnapshot env) {
        if (!configReady) {
            developmentDiagnosticsEnabled = false;
            return;
        }
        developmentDiagnosticsEnabled = CompiliumConfig.DEVELOPMENT_DIAGNOSTICS.get();
        adaptiveEnabled = CompiliumConfig.ADAPTIVE_ENABLED.get();
        allowDiagnosticThrottling = CompiliumConfig.ALLOW_DIAGNOSTIC_THROTTLING.get();
        targetFps = CompiliumConfig.TARGET_FPS.get();
        activeProfileName = CompiliumConfig.PERFORMANCE_PROFILE.get();
        persistLearning = CompiliumConfig.PERSIST_LEARNING.get();
        ModCompatibility.OculusState oculus = env.oculusState();

        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(
                effective("skip_empty_particle_buckets", CompiliumConfig.SKIP_EMPTY_PARTICLE_BUCKETS.get(), true, oculus, env));
        ParticleProviderOptimizer.setEnabled(
                effective("particle_provider_cache", CompiliumConfig.PARTICLE_PROVIDER_CACHE.get(), true, oculus, env));
        EntityCullingOptimizer.setEnabled(
                effective("entity_culling_no_alloc", CompiliumConfig.ENTITY_CULLING_NO_ALLOC.get(), true, oculus, env));
        EntityDistanceOptimizer.setFeatureEnabled(
                effective("entity_distance_manual", true, true, oculus, env));
        EntityDistanceOptimizer.setManualScale(CompiliumConfig.ENTITY_RENDER_SCALE.get());
        EntityDistanceOptimizer.setHostileScale(CompiliumConfig.HOSTILE_ENTITY_RENDER_SCALE.get());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.PASSIVE, CompiliumConfig.PASSIVE_ENTITY_RENDER_SCALE.get());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.AMBIENT, CompiliumConfig.AMBIENT_ENTITY_RENDER_SCALE.get());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.PROJECTILE, CompiliumConfig.PROJECTILE_ENTITY_RENDER_SCALE.get());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.ITEM, CompiliumConfig.ITEM_ENTITY_RENDER_SCALE.get());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.MISC, CompiliumConfig.MISC_ENTITY_RENDER_SCALE.get());
        EntityDistanceOptimizer.setExemptions(CompiliumConfig.ENTITY_DISTANCE_EXEMPTIONS.get());
        EntityNameTagOptimizer.setEnabled(
                effective("entity_name_tag_no_alloc", CompiliumConfig.ENTITY_NAME_TAG_NO_ALLOC.get(), true, oculus, env));
        BlockEntityDistanceOptimizer.setEnabled(
                effective("block_entity_distance_no_alloc", CompiliumConfig.BLOCK_ENTITY_DISTANCE_NO_ALLOC.get(), true, oculus, env));
        BlockEntityDistanceOptimizer.setExemptions(CompiliumConfig.BLOCK_ENTITY_DISTANCE_EXEMPTIONS.get());
        configuredBlockEntityCap = CompiliumConfig.BLOCK_ENTITY_RENDER_CAP.get();
        BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(
                configuredBlockEntityCap,
                effective("block_entity_distance_manual", configuredBlockEntityCap > 0, true, oculus, env));
        CosmeticParticleSettings.enabled = effective(
                "cosmetic_particle_limit", CompiliumConfig.COSMETIC_PARTICLE_LIMIT.get(), true, oculus, env);
        FontWidthCache.setEnabled(
                effective("font_width_cache", CompiliumConfig.FONT_WIDTH_CACHE.get(), true, oculus, env));
        TextWidthOptimizer.setEnabled(
                effective("string_splitter_width_no_alloc", CompiliumConfig.STRING_SPLITTER_WIDTH_NO_ALLOC.get(), true, oculus, env));
        TextWidthOptimizer.setExtendedEnabled(
                effective("string_splitter_extended_no_alloc", CompiliumConfig.STRING_SPLITTER_EXTENDED_NO_ALLOC.get(), true, oculus, env));
        if (effective("diagnostics_overlay", CompiliumConfig.OVERLAY_ENABLED.get(), developmentDiagnosticsEnabled, oculus, env)) {
            DiagnosticOverlay.refresh();
        } else {
            DiagnosticOverlay.disable();
        }
    }

    private static boolean effective(
            String id,
            boolean configured,
            boolean prerequisites,
            ModCompatibility.OculusState oculus,
            ModCompatibility.EnvironmentSnapshot env
    ) {
        return FeatureCompatibilityRegistry.evaluate(
                id, configured, configured && prerequisites, false, true, prerequisites, oculus, env).effective();
    }
}
