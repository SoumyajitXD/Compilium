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
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.diagnostics.FrameTimeRecorder;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import com.soumyajit.compilium.extras.BorderlessFullscreenController;
import com.soumyajit.compilium.extras.DisplayOptions.FullscreenMode;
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
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.glfw.GLFW;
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
    private static Object telemetryLevel;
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
    private static KeyMapping toggleHudKey;
    private static KeyMapping zoomKey;
    private static volatile boolean zoomEnabled = true;
    private static volatile double zoomFactor = 4.0D;
    private static volatile FullscreenMode lastAppliedFullscreenMode = FullscreenMode.WINDOWED;

    private CompiliumClient() { }

    public static void bootstrap() {
        if (bootstrapped) return;
        bootstrapped = true;
        CompiliumConfigService svc = CompiliumConfigService.initializeGlobal(FMLPaths.CONFIGDIR.get());
        svc.addListener((effective, committed) -> refreshFromSnapshot(effective));
        configReady = true;
        refreshFromSnapshot(svc.effective());
        EmbeddiumIntegration.initialize();
        CompiliumVideoOptionsIntegration.initialize();
        MinecraftForge.EVENT_BUS.addListener(CompiliumClient::onRenderTick);
        MinecraftForge.EVENT_BUS.addListener(CompiliumClient::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(CompiliumClient::onComputeFov);
        MinecraftForge.EVENT_BUS.addListener(CompiliumClient::onShutdown);
        MinecraftForge.EVENT_BUS.addListener(CompiliumVideoSettingsAccess::onScreenInit);
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> new CompiliumConfigScreen(parent)));
        Compilium.LOGGER.info("Compilium client bootstrap complete.");
    }

    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("performance_hud", DiagnosticOverlay::renderOverlay);
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        toggleHudKey = new KeyMapping("key.compilium.toggle_hud", GLFW.GLFW_KEY_F8, "key.categories.compilium");
        zoomKey = new KeyMapping("key.compilium.zoom", GLFW.GLFW_KEY_C, "key.categories.compilium");
        event.register(toggleHudKey);
        event.register(zoomKey);
    }

    private static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!zoomEnabled || zoomKey == null || !zoomKey.isDown()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        double factor = Math.max(1.5D, Math.min(12.0D, zoomFactor));
        event.setFOV(event.getFOV() / factor);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || toggleHudKey == null || !configReady) return;
        while (toggleHudKey.consumeClick()) {
            toggleHudOverlay();
        }
    }

    /** Toggles {@code extras.fpsOverlayEnabled} via the authoritative config service. */
    public static boolean toggleHudOverlay() {
        CompiliumConfigService svc = CompiliumConfigService.globalOrNull();
        if (svc == null || svc.recoveryRequired()) return false;
        try {
            var edit = svc.beginEdit();
            boolean next = !edit.getBoolean("extras.fpsOverlayEnabled");
            edit.set("extras.fpsOverlayEnabled", next);
            edit.apply();
            return next;
        } catch (Exception ex) {
            Compilium.LOGGER.warn("Failed to toggle Performance HUD via keybind: {}", ex.toString());
            return false;
        }
    }

    private static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START && configReady) {
            // Continue checking shader state every render tick. Full version and
            // capability snapshots are only needed on a transition or while the
            // manual block-entity cap requires its existing per-tick evaluation.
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
    }

    /**
     * Called once after the outer Minecraft render loop's display update returns.
     * This is a wall-clock swap-return interval, including the previous frame's
     * limiter wait; it is neither GPU execution time nor physical scanout time.
     */
    public static void onFramePresented(boolean rendered) {
            // Retain and retry a failed reversal even when diagnostics have just
            // been disabled. Never replace the runtime while it owns a mutation.
            if (adaptiveRuntime != null && adaptiveRuntime.requiresRecovery()) {
                adaptiveRuntime.stop(System.nanoTime());
                if (adaptiveRuntime.requiresRecovery()) return;
            }
            // Revert adaptive changes even when a pause or loading screen makes
            // the current frame ineligible for telemetry sampling.
            if (adaptiveRuntime != null && (!configReady || !developmentDiagnosticsEnabled
                    || !adaptiveEnabled || !anyAdaptiveAuthorized())) {
                adaptiveRuntime.stop(System.nanoTime());
                learning = adaptiveRuntime.snapshot();
                saveLearning();
                if (adaptiveRuntime.requiresRecovery()) return;
                adaptiveRuntime = null;
            }
            if (configReady && (developmentDiagnosticsEnabled || CompiliumConfigService.effectiveOrDefaults().fpsOverlayEnabled())) {
                if (frameTimes == null) {
                    frameTimes = new FrameTimeRecorder(8192);
                }
                Minecraft mc = Minecraft.getInstance();
                if (telemetryLevel != mc.level) {
                    frameTimes.reset();
                    telemetryLevel = mc.level;
                    if (adaptiveEngine != null) adaptiveEngine.resetObservations();
                }
                if (!rendered || mc.isPaused() || mc.level == null || mc.getOverlay() != null || !mc.isWindowActive()) {
                    if (adaptiveRuntime != null) {
                        adaptiveRuntime.stop(System.nanoTime());
                        learning = adaptiveRuntime.snapshot();
                        saveLearning();
                        if (!adaptiveRuntime.requiresRecovery()) adaptiveRuntime = null;
                    }
                    frameTimes.markDiscontinuity();
                    return;
                }
                long now = System.nanoTime();
                double intervalMs = frameTimes.recordNanos(now);
                if (!Double.isFinite(intervalMs) || intervalMs <= 0.0D) {
                    recordingFrames = true;
                    return;
                }
                if (!developmentDiagnosticsEnabled) {
                    if (adaptiveRuntime != null) {
                        adaptiveRuntime.stop(now);
                        learning = adaptiveRuntime.snapshot();
                        saveLearning();
                        if (!adaptiveRuntime.requiresRecovery()) adaptiveRuntime = null;
                    }
                    recordingFrames = true;
                    return;
                }
                if (adaptiveEngine == null) adaptiveEngine = new AdaptiveEngine();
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

    private static boolean anyAdaptiveAuthorized() {
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        return allowDiagnosticThrottling
                || CosmeticParticleSettings.adaptiveAuthorized
                || snap.allowAdaptiveEntityDistance()
                || snap.allowAdaptiveCloudDistance()
                || snap.allowAdaptiveSectionDistance()
                || snap.allowAdaptiveEntityShadows()
                || snap.allowAdaptiveBlockEntityDistance()
                || snap.allowAdaptiveTextureAnimations()
                || snap.allowAdaptiveAmbientTicks();
    }

    public static FrameTimeRecorder frameTimes() {
        if (frameTimes == null) {
            frameTimes = new FrameTimeRecorder(8192);
        }
        return frameTimes;
    }

    public static int activeOptimizationCount() {
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        int count = 0;
        if (snap.skipEmptyParticleBuckets()) count++;
        if (snap.particleProviderCache()) count++;
        if (snap.entityCullingNoAlloc()) count++;
        if (snap.blockEntityDistanceNoAlloc()) count++;
        if (snap.fontWidthCache()) count++;
        if (snap.stringSplitterWidthNoAlloc()) count++;
        if (snap.stringSplitterExtendedNoAlloc()) count++;
        if (snap.entityNameTagNoAlloc()) count++;
        return count;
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
        org.compilium.diagnostics.TextureDiagnostics.reportMissingOnShutdown();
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
        refreshFromSnapshot(CompiliumConfigService.effectiveOrDefaults());
    }

    public static void refreshFromSnapshot(CompiliumConfigSnapshot snap) {
        ModCompatibility.EnvironmentSnapshot env = captureEnvironment();
        lastOculusState = env.oculusState();
        refreshRuntimeGates(env, snap);
        if (configReady) {
            CosmeticParticleSettings.refresh(snap);
            boolean cosmeticEffective = FeatureCompatibilityRegistry.evaluate(
                    "cosmetic_particle_limit",
                    snap.cosmeticParticleLimit(),
                    snap.cosmeticParticleLimit(),
                    false,
                    true,
                    true,
                    lastOculusState,
                    env
            ).effective();
            CosmeticParticleSettings.enabled = cosmeticEffective;
        }
    }

    public static void onResourceReload() {
        FontWidthCacheRegistry.invalidateAll();
        ParticleProviderOptimizer.invalidateAll();
        // Reload work is a lifecycle discontinuity, even when no loading overlay
        // was visible to the presentation hook.
        if (frameTimes != null) frameTimes.markDiscontinuity();
        if (adaptiveEngine != null) adaptiveEngine.resetObservations();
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
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        return switch (id) {
            case "skip_empty_particle_buckets" -> snap.skipEmptyParticleBuckets();
            case "particle_provider_cache" -> snap.particleProviderCache();
            case "entity_culling_no_alloc" -> snap.entityCullingNoAlloc();
            case "block_entity_distance_no_alloc" -> snap.blockEntityDistanceNoAlloc();
            case "font_width_cache" -> snap.fontWidthCache();
            case "string_splitter_width_no_alloc" -> snap.stringSplitterWidthNoAlloc();
            case "string_splitter_extended_no_alloc" -> snap.stringSplitterExtendedNoAlloc();
            case "entity_name_tag_no_alloc" -> snap.entityNameTagNoAlloc();
            case "cosmetic_particle_limit" -> snap.cosmeticParticleLimit();
            case "entity_distance_manual" -> snap.entityRenderScale() < 0.999
                    || snap.hostileEntityRenderScale() < 0.999
                    || snap.passiveEntityRenderScale() < 0.999
                    || snap.ambientEntityRenderScale() < 0.999
                    || snap.projectileEntityRenderScale() < 0.999
                    || snap.itemEntityRenderScale() < 0.999
                    || snap.miscEntityRenderScale() < 0.999;
            case "block_entity_distance_manual" -> snap.blockEntityRenderCap() > 0;
            case "diagnostic_prediction_throttle" -> snap.allowDiagnosticThrottling();
            case "particle_budget" -> snap.allowAdaptiveParticles();
            case "entity_distance" -> snap.allowAdaptiveEntityDistance();
            case "entity_shadows" -> snap.allowAdaptiveEntityShadows();
            case "cloud_distance" -> snap.allowAdaptiveCloudDistance();
            case "section_distance" -> snap.allowAdaptiveSectionDistance();
            case "block_entity_distance" -> snap.allowAdaptiveBlockEntityDistance();
            case "texture_animations" -> snap.allowAdaptiveTextureAnimations();
            case "ambient_ticks" -> snap.allowAdaptiveAmbientTicks();
            case "diagnostics_overlay" -> snap.overlayEnabled() || snap.fpsOverlayEnabled();
            default -> false;
        };
    }

    private static boolean isFeatureProtected(String id) {
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        return switch (id) {
            case "particle_budget" -> snap.protectParticleBudget();
            case "entity_distance" -> snap.protectEntityDistance();
            case "entity_shadows" -> snap.protectEntityShadows();
            case "cloud_distance" -> snap.protectCloudDistance();
            case "section_distance" -> snap.protectSectionDistance();
            case "block_entity_distance" -> snap.protectBlockEntityDistance();
            case "texture_animations" -> snap.protectTextureAnimations();
            case "ambient_ticks" -> snap.protectAmbientTicks();
            default -> false;
        };
    }

    private static ModCompatibility.EnvironmentSnapshot captureEnvironment() {
        EmbeddiumIntegration.Capabilities caps = EmbeddiumIntegration.capabilities();
        return ModCompatibility.captureEnvironment(lastOculusState, caps.cloudDistanceApi(), caps.sectionDistanceFilterApi());
    }

    /** Forge config lifecycle hook; authoritative values always come from CompiliumConfigService. */
    public static void onConfigEvent(ModConfigEvent event) {
        if (event.getConfig().getType() != ModConfig.Type.CLIENT || event.getConfig().getSpec() != CompiliumConfig.SPEC) return;
        CosmeticParticleSettings.onConfigEvent(event);
        if (event instanceof ModConfigEvent.Unloading) {
            return;
        }
        configReady = true;
        refreshRuntimeGates();
    }

    private static void refreshRuntimeGates() {
        ModCompatibility.EnvironmentSnapshot env = captureEnvironment();
        lastOculusState = env.oculusState();
        refreshRuntimeGates(env, CompiliumConfigService.effectiveOrDefaults());
    }

    private static void refreshRuntimeGates(ModCompatibility.EnvironmentSnapshot env) {
        refreshRuntimeGates(env, CompiliumConfigService.effectiveOrDefaults());
    }

    /** Config values are cached from the authoritative CompiliumConfigSnapshot, never read from ForgeConfigSpec. */
    private static void refreshRuntimeGates(ModCompatibility.EnvironmentSnapshot env, CompiliumConfigSnapshot snap) {
        if (!configReady) {
            developmentDiagnosticsEnabled = false;
            return;
        }
        developmentDiagnosticsEnabled = snap.developmentDiagnostics();
        adaptiveEnabled = snap.adaptiveEnabled();
        allowDiagnosticThrottling = snap.allowDiagnosticThrottling();
        targetFps = snap.targetFps();
        activeProfileName = snap.performanceProfile();
        persistLearning = snap.persistLearning();
        ModCompatibility.OculusState oculus = env.oculusState();

        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(
                effective("skip_empty_particle_buckets", snap.skipEmptyParticleBuckets(), true, oculus, env));
        ParticleProviderOptimizer.setEnabled(
                effective("particle_provider_cache", snap.particleProviderCache(), true, oculus, env));
        EntityCullingOptimizer.setEnabled(
                effective("entity_culling_no_alloc", snap.entityCullingNoAlloc(), true, oculus, env));
        EntityDistanceOptimizer.setFeatureEnabled(
                effective("entity_distance_manual", true, true, oculus, env));
        EntityDistanceOptimizer.setManualScale(snap.entityRenderScale());
        EntityDistanceOptimizer.setHostileScale(snap.hostileEntityRenderScale());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.PASSIVE, snap.passiveEntityRenderScale());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.AMBIENT, snap.ambientEntityRenderScale());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.PROJECTILE, snap.projectileEntityRenderScale());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.ITEM, snap.itemEntityRenderScale());
        EntityDistanceOptimizer.setCategoryScale(EntityDistanceOptimizer.EntityCategory.MISC, snap.miscEntityRenderScale());
        EntityDistanceOptimizer.setExemptions(snap.entityDistanceExemptions());
        EntityDistanceOptimizer.setMaxDistanceCulling(
                snap.useMaxEntityDistance(),
                snap.entityMaxDistanceHorizontal(),
                snap.entityMaxDistanceVertical());
        EntityNameTagOptimizer.setEnabled(
                effective("entity_name_tag_no_alloc", snap.entityNameTagNoAlloc(), true, oculus, env));
        BlockEntityDistanceOptimizer.setEnabled(
                effective("block_entity_distance_no_alloc", snap.blockEntityDistanceNoAlloc(), true, oculus, env));
        BlockEntityDistanceOptimizer.setExemptions(snap.blockEntityDistanceExemptions());
        BlockEntityDistanceOptimizer.setMaxDistanceCulling(
                snap.useMaxBlockEntityDistance(),
                snap.blockEntityMaxDistanceHorizontal(),
                snap.blockEntityMaxDistanceVertical());
        configuredBlockEntityCap = snap.blockEntityRenderCap();
        BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(
                configuredBlockEntityCap,
                effective("block_entity_distance_manual", configuredBlockEntityCap > 0, true, oculus, env));
        CosmeticParticleSettings.refresh(snap);
        CosmeticParticleSettings.enabled = effective(
                "cosmetic_particle_limit", snap.cosmeticParticleLimit(), true, oculus, env);
        EntityShadowOptimizer.setManualDisabled(!snap.entityShadowsEnabled());
        TextureAnimationThrottler.setManualDisabled(!snap.textureAnimationsEnabled());
        AmbientTickBudget.setManualDisabled(!snap.ambientParticlesEnabled());
        EmbeddiumIntegration.setManualCloudDistance(snap.cloudDistanceChunks());
        FullscreenMode fsMode = FullscreenMode.parse(snap.fullscreenMode());
        if (fsMode != lastAppliedFullscreenMode && Minecraft.getInstance() != null && Minecraft.getInstance().getWindow() != null) {
            lastAppliedFullscreenMode = fsMode;
            BorderlessFullscreenController.applyMode(fsMode);
        }
        zoomEnabled = snap.zoomEnabled();
        zoomFactor = snap.zoomFactor();
        FontWidthCache.setEnabled(
                effective("font_width_cache", snap.fontWidthCache(), true, oculus, env));
        TextWidthOptimizer.setEnabled(
                effective("string_splitter_width_no_alloc", snap.stringSplitterWidthNoAlloc(), true, oculus, env));
        TextWidthOptimizer.setExtendedEnabled(
                effective("string_splitter_extended_no_alloc", snap.stringSplitterExtendedNoAlloc(), true, oculus, env));
        boolean showOverlay = snap.fpsOverlayEnabled()
                || snap.showCoordinates()
                || snap.showClock()
                || effective("diagnostics_overlay", snap.overlayEnabled(), developmentDiagnosticsEnabled, oculus, env);
        if (showOverlay) {
            DiagnosticOverlay.refresh(snap);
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
