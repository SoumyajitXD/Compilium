package com.soumyajit.compilium.client;

import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.AdaptiveEngine;
import com.soumyajit.compilium.caie.AmbientTickAdaptiveAction;
import com.soumyajit.compilium.caie.BlockEntityDistanceAdaptiveAction;
import com.soumyajit.compilium.caie.CaieOverheadTracker;
import com.soumyajit.compilium.caie.CaieSafetySupervisor;
import com.soumyajit.compilium.caie.CloudDistanceAdaptiveAction;
import com.soumyajit.compilium.caie.EntityDistanceAdaptiveAction;
import com.soumyajit.compilium.caie.EntityShadowAdaptiveAction;
import com.soumyajit.compilium.caie.FeaturePipeline;
import com.soumyajit.compilium.caie.HardwareCapabilityProfile;
import com.soumyajit.compilium.caie.MovementAwareObserver;
import com.soumyajit.compilium.caie.ParticleAdaptiveAction;
import com.soumyajit.compilium.caie.RegimeDetector;
import com.soumyajit.compilium.caie.SectionDistanceAdaptiveAction;
import com.soumyajit.compilium.caie.TextureAnimationAdaptiveAction;
import com.soumyajit.compilium.caie.WorkloadClassifier;
import com.soumyajit.compilium.caie.WorkloadTelemetry;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import com.soumyajit.compilium.compatibility.AdaptiveFeatureRegistry;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.integration.embeddium.EmbeddiumIntegration;
import com.soumyajit.compilium.optimization.AmbientTickBudget;
import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityShadowOptimizer;
import com.soumyajit.compilium.optimization.TextureAnimationThrottler;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.fml.ModList;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Render-thread-confined CAIE 2.0 adaptive runtime integrating FeaturePipeline,
 * RegimeDetector, MovementAwareObserver, ModCompatibility, EmbeddiumIntegration,
 * CaieOverheadTracker, and all eight Minecraft-facing adaptive controllers.
 */
final class DiagnosticAdaptiveRuntime {
    private static final long WINDOW = 2_000_000_000L, WARMUP = 15_000_000_000L;
    private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
    private final AdaptiveController controller;
    private final AdaptiveEngine predictor;
    private final PerformanceProfile profile;
    private final WorkloadTelemetry telemetry = new WorkloadTelemetry(512);
    private final FeaturePipeline featurePipeline = new FeaturePipeline(512);
    private final RegimeDetector regimeDetector = new RegimeDetector();
    private final CaieOverheadTracker overheadTracker = new CaieOverheadTracker();
    private final CaieSafetySupervisor safetySupervisor = new CaieSafetySupervisor();
    private HardwareCapabilityProfile hardwareProfile;

    private WorkloadTelemetry.Snapshot latestTelemetry;
    private FeaturePipeline.MutableFeatures latestFeatures;
    private RegimeDetector.Status latestRegime = new RegimeDetector.Status(RegimeDetector.Regime.STABLE, false, 0, 0, 0);
    private WorkloadClassifier.Result classification = new WorkloadClassifier.Result(WorkloadClassifier.Kind.UNKNOWN, 0, "no observations");

    private long start, warmupUntil, gcStart;
    private int samples, sequence;
    private double sum, x, y, z, yawDeltaAccum, pitchDeltaAccum;
    private float prevYaw, prevPitch;
    private boolean anchored, throttled, diagnosticAllowed, particlePressure, entityPressure, ambientTickPressure;
    private long particleStart, ambientTickStart;
    private int entityCount;
    private Object world;
    private String dimensionId;
    private ModCompatibility.OculusState oculusState = ModCompatibility.OculusState.ABSENT;

    DiagnosticAdaptiveRuntime(AdaptiveEngine predictor, int targetFps, PerformanceProfile profile) {
        this.predictor = predictor;
        this.profile = profile;

        AdaptiveController.Action diagnostic = new AdaptiveController.Action() {
            public String id() { return "diagnostic_prediction_throttle"; }
            public String conflictGroup() { return "diagnostics"; }
            public double qualityCost() { return 0.0; }
            public double switchingCost() { return 0.01; }
            public boolean permitted() { return diagnosticAllowed; }
            public boolean apply() { throttled = true; return true; }
            public void rollback() { throttled = false; }
        };

        ParticleAdaptiveAction.Runtime particleRuntime = new ParticleAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return eligible(AdaptiveFeatureRegistry.Feature.PARTICLE_BUDGET, CosmeticParticleSettings.adaptiveAuthorized, snap.protectParticleBudget(), true);
            }
            public boolean pressure() { return particlePressure; }
            public int baselineBudget() { return CosmeticParticleSettings.budget; }
            public int minimumBudget() { return CosmeticParticleSettings.minimumBudget; }
            public long settingsVersion() { return CosmeticParticleSettings.version(); }
            public void applyTemporaryBudget(int budget) { CosmeticParticleSettings.setTemporaryBudget(budget); }
            public void clearTemporaryBudget() { CosmeticParticleSettings.clearTemporaryBudget(); }
        };

        EntityDistanceAdaptiveAction.Runtime entityDistRuntime = new EntityDistanceAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return com.soumyajit.compilium.compatibility.AdaptiveFeatureRegistry.manualEntityDistanceAllowsAdaptation(snap.entityRenderScale())
                        && eligible(AdaptiveFeatureRegistry.Feature.ENTITY_DISTANCE, snap.allowAdaptiveEntityDistance(), snap.protectEntityDistance(), true);
            }
            public boolean compatible() { return ModCompatibility.canAdjustEntityDistance(oculusState); }
            public boolean entityPressure() { return entityPressure; }
            public double userBaseScale() { return Minecraft.getInstance().options.entityDistanceScaling().get(); }
            public double temporaryScale() { return EntityDistanceOptimizer.distanceScale(); }
            public double minimumScale() { return CompiliumConfigService.effectiveOrDefaults().minAdaptiveEntityDistance(); }
            public void setTemporaryScale(double scale) { EntityDistanceOptimizer.setDistanceScale(scale); }
        };

        CloudDistanceAdaptiveAction.Runtime cloudRuntime = new CloudDistanceAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return eligible(AdaptiveFeatureRegistry.Feature.CLOUD_DISTANCE, snap.allowAdaptiveCloudDistance(), snap.protectCloudDistance(), true);
            }
            public boolean apiAvailable() { return EmbeddiumIntegration.capabilities().cloudDistanceApi(); }
            public boolean compatible() { return ModCompatibility.canAdjustCloudDistance(oculusState); }
            public boolean cloudsVisible() { return Minecraft.getInstance().options.getCloudsType() != CloudStatus.OFF; }
            public int minimumCloudChunks() { return CompiliumConfigService.effectiveOrDefaults().minAdaptiveCloudChunks(); }
            public int currentEffectiveRenderDistance() { return Minecraft.getInstance().options.getEffectiveRenderDistance(); }
            public void applyCloudDistance(int chunks) { EmbeddiumIntegration.setTemporaryCloudDistance(chunks); }
            public void clearCloudDistance() { EmbeddiumIntegration.clearTemporaryCloudDistance(); }
        };

        SectionDistanceAdaptiveAction.Runtime sectionRuntime = new SectionDistanceAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return eligible(AdaptiveFeatureRegistry.Feature.SECTION_DISTANCE, snap.allowAdaptiveSectionDistance(), snap.protectSectionDistance(), true);
            }
            public boolean apiAvailable() { return EmbeddiumIntegration.capabilities().sectionDistanceFilterApi(); }
            public boolean compatible() { return ModCompatibility.canAdjustSectionDistance(oculusState); }
            public int currentRenderDistance() { return Minecraft.getInstance().options.renderDistance().get(); }
            public float minimumScale() { return (float) CompiliumConfigService.effectiveOrDefaults().minAdaptiveSectionScale(); }
            public void applySectionScale(float scale) { EmbeddiumIntegration.setTemporarySectionDistanceScale(scale); }
            public void clearSectionScale() { EmbeddiumIntegration.clearTemporarySectionDistanceScale(); }
        };

        EntityShadowAdaptiveAction.Runtime shadowRuntime = new EntityShadowAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return eligible(AdaptiveFeatureRegistry.Feature.ENTITY_SHADOWS, snap.allowAdaptiveEntityShadows(), snap.protectEntityShadows(), true);
            }
            public boolean compatible() { return ModCompatibility.canAdjustEntityShadows(oculusState); }
            public boolean entityPressure() { return entityPressure; }
            public boolean shadowsEnabledInOptions() { return Minecraft.getInstance().options.entityShadows().get(); }
            public void setTemporaryShadowsDisabled(boolean disabled) { EntityShadowOptimizer.setTemporarilyDisabled(disabled); }
            public boolean isTemporaryShadowsDisabled() { return EntityShadowOptimizer.isTemporarilyDisabled(); }
        };

        BlockEntityDistanceAdaptiveAction.Runtime beDistRuntime = new BlockEntityDistanceAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return com.soumyajit.compilium.compatibility.AdaptiveFeatureRegistry.manualBlockEntityDistanceAllowsAdaptation(snap.blockEntityRenderCap())
                        && eligible(AdaptiveFeatureRegistry.Feature.BLOCK_ENTITY_DISTANCE, snap.allowAdaptiveBlockEntityDistance(), snap.protectBlockEntityDistance(), true);
            }
            public boolean compatible() { return ModCompatibility.canAdjustBlockEntityDistance(oculusState); }
            public boolean blockEntityPressure() { return true; }
            public double currentScale() { return BlockEntityDistanceOptimizer.distanceScale(); }
            public double minimumScale() { return CompiliumConfigService.effectiveOrDefaults().minAdaptiveBlockEntityScale(); }
            public void applyDistanceScale(double scale) { BlockEntityDistanceOptimizer.setDistanceScale(scale); }
            public void clearDistanceScale() { BlockEntityDistanceOptimizer.resetDistanceScale(); }
        };

        TextureAnimationAdaptiveAction.Runtime texAnimRuntime = new TextureAnimationAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return eligible(AdaptiveFeatureRegistry.Feature.TEXTURE_ANIMATIONS, snap.allowAdaptiveTextureAnimations(), snap.protectTextureAnimations(), true);
            }
            public boolean compatible() { return ModCompatibility.canAdjustTextureAnimations(oculusState); }
            public boolean animationPressure() { return true; }
            public int currentInterval() { return TextureAnimationThrottler.getInterval(); }
            public int maximumInterval() { return CompiliumConfigService.effectiveOrDefaults().maxAdaptiveTextureInterval(); }
            public void applyTickInterval(int interval) { TextureAnimationThrottler.setInterval(interval); }
            public void clearTickInterval() { TextureAnimationThrottler.reset(); }
        };

        AmbientTickAdaptiveAction.Runtime ambientTickRuntime = new AmbientTickAdaptiveAction.Runtime() {
            public boolean authorized() {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                return eligible(AdaptiveFeatureRegistry.Feature.AMBIENT_TICKS, snap.allowAdaptiveAmbientTicks(), snap.protectAmbientTicks(), true);
            }
            public boolean compatible() { return ModCompatibility.canAdjustAmbientTicks(oculusState); }
            public boolean pressure() { return ambientTickPressure || particlePressure; }
            public double currentScale() { return AmbientTickBudget.getScale(); }
            public double minimumScale() { return CompiliumConfigService.effectiveOrDefaults().minAdaptiveAmbientTickScale(); }
            public void applyAmbientScale(double scale) { AmbientTickBudget.setScale(scale); }
            public void clearAmbientScale() { AmbientTickBudget.reset(); }
        };

        List<AdaptiveController.Action> actions = new ArrayList<>();
        actions.add(new ParticleAdaptiveAction(particleRuntime, ParticleAdaptiveAction.Level.GENTLE));
        actions.add(new ParticleAdaptiveAction(particleRuntime, ParticleAdaptiveAction.Level.STANDARD));
        actions.add(new ParticleAdaptiveAction(particleRuntime, ParticleAdaptiveAction.Level.MODERATE));
        actions.add(new ParticleAdaptiveAction(particleRuntime, ParticleAdaptiveAction.Level.FIRM));
        actions.add(new EntityDistanceAdaptiveAction(entityDistRuntime, EntityDistanceAdaptiveAction.Level.SLIGHT));
        actions.add(new EntityDistanceAdaptiveAction(entityDistRuntime, EntityDistanceAdaptiveAction.Level.MODERATE));
        actions.add(new EntityDistanceAdaptiveAction(entityDistRuntime, EntityDistanceAdaptiveAction.Level.STRONG));
        actions.add(new CloudDistanceAdaptiveAction(cloudRuntime, CloudDistanceAdaptiveAction.Level.REDUCED));
        actions.add(new CloudDistanceAdaptiveAction(cloudRuntime, CloudDistanceAdaptiveAction.Level.COMPACT));
        actions.add(new CloudDistanceAdaptiveAction(cloudRuntime, CloudDistanceAdaptiveAction.Level.MINIMAL));
        actions.add(new SectionDistanceAdaptiveAction(sectionRuntime, SectionDistanceAdaptiveAction.Level.SLIGHT));
        actions.add(new SectionDistanceAdaptiveAction(sectionRuntime, SectionDistanceAdaptiveAction.Level.MODERATE));
        actions.add(new SectionDistanceAdaptiveAction(sectionRuntime, SectionDistanceAdaptiveAction.Level.COMPACT));
        actions.add(new EntityShadowAdaptiveAction(shadowRuntime));
        actions.add(new BlockEntityDistanceAdaptiveAction(beDistRuntime, BlockEntityDistanceAdaptiveAction.Level.SLIGHT));
        actions.add(new BlockEntityDistanceAdaptiveAction(beDistRuntime, BlockEntityDistanceAdaptiveAction.Level.MODERATE));
        actions.add(new BlockEntityDistanceAdaptiveAction(beDistRuntime, BlockEntityDistanceAdaptiveAction.Level.MINIMAL));
        actions.add(new TextureAnimationAdaptiveAction(texAnimRuntime, TextureAnimationAdaptiveAction.Level.HALF_RATE));
        actions.add(new TextureAnimationAdaptiveAction(texAnimRuntime, TextureAnimationAdaptiveAction.Level.QUARTER_RATE));
        actions.add(new AmbientTickAdaptiveAction(ambientTickRuntime, AmbientTickAdaptiveAction.Level.REDUCED));
        actions.add(new AmbientTickAdaptiveAction(ambientTickRuntime, AmbientTickAdaptiveAction.Level.MINIMAL));
        actions.add(diagnostic);

        this.controller = new AdaptiveController(actions, 1000.0 / targetFps, profile);
        this.controller.setSettlingNanos(WINDOW);
        this.hardwareProfile = HardwareCapabilityProfile.capture(null, oculusState == ModCompatibility.OculusState.SHADERS_ENABLED);
    }

    private boolean eligible(AdaptiveFeatureRegistry.Feature feature, boolean configured, boolean protectedSetting, boolean prerequisites) {
        return AdaptiveFeatureRegistry.eligible(feature, configured, protectedSetting,
                profile.allowsAdaptiveQualityReductions(), prerequisites, oculusState);
    }
    void frame(double intervalMs, long now, boolean permitted) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        diagnosticAllowed = permitted;
        ModCompatibility.OculusState previousOculusState = oculusState;
        oculusState = ModCompatibility.detectOculusState(ModList.get().isLoaded("oculus"));
        if (previousOculusState != oculusState) {
            // Revoke temporary settings before a new shader state can render another frame.
            // Observations collected across this transition are not comparable either.
            stop(now);
            regimeDetector.reset();
        }
        controller.revalidatePermissions(now);
        boolean available = player != null && mc.level != null && mc.screen == null && mc.getOverlay() == null && mc.isWindowActive();
        if (!available) {
            stop(now);
            return;
        }
        String currentDimension = mc.level.dimension().location().toString();
        if (world != mc.level || (dimensionId != null && !dimensionId.equals(currentDimension))) {
            stop(now);
            world = mc.level;
            dimensionId = currentDimension;
            warmupUntil = now + WARMUP;
            regimeDetector.reset();
            featurePipeline.reset();
            predictor.resetObservations();
            safetySupervisor.reset();
        }
        boolean limited = mc.options.enableVsync().get() || mc.options.framerateLimit().get() < Options.UNLIMITED_FRAMERATE_CUTOFF;
        if (limited || now < warmupUntil) {
            stopWindow(now);
            controller.disable(now);
            predictor.observeFrame(intervalMs);
            return;
        }
        if (!anchored) {
            x = player.getX(); y = player.getY(); z = player.getZ();
            prevYaw = player.getYRot(); prevPitch = player.getXRot();
            yawDeltaAccum = 0.0; pitchDeltaAccum = 0.0;
            start = now;
            gcStart = gcCount();
            particleStart = CosmeticParticleSettings.counts().attempts();
            ambientTickStart = AmbientTickBudget.attempts();
            entityCount = mc.level.getEntityCount();
            anchored = true;
        }
        float curYaw = player.getYRot(), curPitch = player.getXRot();
        yawDeltaAccum += Math.abs(curYaw - prevYaw);
        pitchDeltaAccum += Math.abs(curPitch - prevPitch);
        prevYaw = curYaw;
        prevPitch = curPitch;

        telemetry.record(intervalMs);
        featurePipeline.recordFrame(intervalMs);
        if (Double.isFinite(intervalMs) && intervalMs > 0 && intervalMs <= 10000) {
            sum += intervalMs;
            samples++;
        }
        if (!throttled || (++sequence & 3) == 0) {
            long f0 = System.nanoTime();
            predictor.observeFrame(intervalMs);
            overheadTracker.recordForecast(System.nanoTime() - f0);
        }
        if (now - start >= WINDOW) {
            long tickStart = System.nanoTime();
            long gcEnd = gcCount();
            long gcDelta = gcStart < 0 || gcEnd < 0 ? -1 : Math.max(0, gcEnd - gcStart);
            double distMoved = Math.sqrt(Math.pow(player.getX() - x, 2) + Math.pow(player.getY() - y, 2) + Math.pow(player.getZ() - z, 2));
            double durationSec = (now - start) / 1_000_000_000.0;
            MovementAwareObserver.Assessment motion = MovementAwareObserver.assess(
                    distMoved, yawDeltaAccum, pitchDeltaAccum, durationSec, profile.maxMotionIntensity());

            latestTelemetry = telemetry.snapshot();
            Runtime runtime = Runtime.getRuntime();
            long heapUsed = runtime.totalMemory() - runtime.freeMemory();
            long heapMax = runtime.maxMemory();

            long particleAttempts = CosmeticParticleSettings.counts().attempts() - particleStart;
            particlePressure = particleAttempts >= Math.max(80L, 20L * CosmeticParticleSettings.budget);
            long ambientAttempts = AmbientTickBudget.attempts() - ambientTickStart;
            ambientTickPressure = ambientAttempts >= 400L;
            entityCount = mc.level.getEntityCount();
            entityPressure = entityCount >= 60;

            boolean shadersActive = oculusState == ModCompatibility.OculusState.SHADERS_ENABLED;
            hardwareProfile = HardwareCapabilityProfile.capture(null, shadersActive);
            long featStart = System.nanoTime();
            latestFeatures = featurePipeline.extractMutable(
                    1000.0 / Math.max(20, profile.targetFps() > 0 ? profile.targetFps() : 60),
                    particleAttempts / Math.max(0.5, durationSec),
                    entityCount,
                    0,
                    motion.intensity(),
                    heapMax > 0 ? (double) heapUsed / heapMax : 0.0,
                    gcDelta,
                    shadersActive,
                    motion.confidenceWeight()
            );
            overheadTracker.recordFeatureExtract(System.nanoTime() - featStart);

            latestRegime = regimeDetector.observe(latestFeatures.meanMs(), latestFeatures.madMs());
            if (latestRegime.shiftDetected()) {
                predictor.notifyRegimeShift();
            }
            classification = WorkloadClassifier.classify(latestFeatures, latestRegime);

            String bucket = buildContextBucket(particlePressure, entityPressure, shadersActive);
            boolean gcContaminated = gcStart < 0 || gcEnd < 0 || gcStart != gcEnd;
            double meanMs = samples == 0 ? Double.NaN : sum / samples;
            double p95Ms = latestFeatures != null ? latestFeatures.p95Ms() : meanMs;
            double p99Ms = latestFeatures != null ? latestFeatures.p99Ms() : p95Ms;
            double stutterRate = latestFeatures != null ? latestFeatures.stutterRate() : 0.0;

            String prevActive = controller.activeActionId();
            long ctrlStart = System.nanoTime();
            if (!safetySupervisor.isTripped()) {
                controller.tick(AdaptiveController.Window.movementAware(
                        bucket,
                        meanMs,
                        samples,
                        start,
                        now,
                        motion.usableForObservation() ? motion.confidenceWeight() : 0.0,
                        gcContaminated,
                        latestRegime.shiftDetected(),
                        false,
                        p95Ms,
                        p99Ms,
                        stutterRate,
                        // This predictor continues observing treated frames, so its output
                        // is not an estimate of the untreated counterfactual.
                        Double.NaN
                ), featurePipeline.latestVector(), now);
            } else {
                controller.disable(now);
            }
            long ctrlEnd = System.nanoTime();
            overheadTracker.recordControllerTick(ctrlEnd - ctrlStart);
            double tickMicros = (ctrlEnd - ctrlStart) / 1000.0;
            boolean ok = safetySupervisor.observeTelemetry(meanMs)
                    && safetySupervisor.observeOverhead(tickMicros)
                    && safetySupervisor.observeRollbackResult(controller.state() != AdaptiveController.State.DEGRADED)
                    && safetySupervisor.observeModelState(
                            Double.isFinite(predictor.predictedFrameMs()) || predictor.observationCount() == 0);
            if (ok && !prevActive.equals(controller.activeActionId())) {
                ok = safetySupervisor.observeActionTransition(now);
            }
            if (!ok) {
                controller.disable(now);
            }
            stopWindow(now);
        }
    }

    private static String buildContextBucket(boolean particleHigh, boolean entityHigh, boolean shaders) {
        return (particleHigh ? "p1" : "p0") + "_" + (entityHigh ? "e1" : "e0") + "_" + (shaders ? "s1" : "s0");
    }

    void notifyResourceReload(long nowNanos) {
        controller.resetForLifecycleTransition(nowNanos, "resource reload");
        particlePressure = false;
        entityPressure = false;
        ambientTickPressure = false;
        regimeDetector.reset();
        featurePipeline.reset();
        predictor.resetObservations();
        stopWindow(nowNanos);
        warmupUntil = nowNanos + WARMUP;
    }

    void stop(long now) {
        controller.disable(now);
        particlePressure = false;
        entityPressure = false;
        ambientTickPressure = false;
        stopWindow(now);
        world = null;
        dimensionId = null;
        warmupUntil = now + WARMUP;
    }

    private void stopWindow(long now) {
        telemetry.reset();
        anchored = false;
        samples = 0;
        sum = 0;
        start = now;
    }

    private long gcCount() {
        long total = 0;
        for (GarbageCollectorMXBean gc : collectors) {
            long n = gc.getCollectionCount();
            if (n < 0) return -1;
            total += n;
        }
        return total;
    }

    String state() { return controller.state() + " [" + controller.activeActionId() + "]: " + controller.explanation(); }
    boolean requiresRecovery() { return controller.state() == AdaptiveController.State.DEGRADED; }
    String controllerStateName() { return safetySupervisor.isTripped() ? "SAFE_FALLBACK" : controller.state().name(); }
    String classification() { return classification.kind() + " (" + latestRegime.regime() + "): " + classification.explanation(); }
    List<String> activeActionIds() { return controller.activeActionIds(); }
    long validObservations() { return controller.validObservations(); }
    long rejectedObservations() { return controller.rejectedObservations(); }
    String lastDecisionExplanation() { return controller.lastDecisionExplanation(); }
    String lastRollbackReason() { return controller.lastRollbackReason(); }
    CaieOverheadTracker.Snapshot overheadSnapshot() { return overheadTracker.snapshot(); }
    WorkloadTelemetry.Snapshot telemetry() { return latestTelemetry; }
    Map<String, AdaptiveController.Estimate> snapshot() { return controller.snapshot(); }
    void restore(Map<String, AdaptiveController.Estimate> values) { controller.restore(values); }
    void resetLearning() { controller.resetLearning(); safetySupervisor.reset(); }
    double qualityBudgetUsed() { return controller.activeQualityBudgetUsed(); }
    double maxQualityBudget() { return profile.maxQualityBudget(); }
    boolean safetyTripped() { return safetySupervisor.isTripped(); }
    String safetyReason() { return safetySupervisor.lastSafetyTripReason(); }
    HardwareCapabilityProfile hardwareProfile() { return hardwareProfile; }
}
