package com.soumyajit.compilium.client;

import com.soumyajit.compilium.caie.AdaptiveAdvisory;
import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.AdaptiveEngine;
import com.soumyajit.compilium.caie.AmbientTickAdaptiveAction;
import com.soumyajit.compilium.caie.BlockEntityDistanceAdaptiveAction;
import com.soumyajit.compilium.caie.CaieDiagnosticState;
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
import com.soumyajit.compilium.ml.CamlEngine;
import com.soumyajit.compilium.ml.CamlLifecycleEvent;
import com.soumyajit.compilium.ml.CamlPrediction;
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

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Render-thread-confined CAIE 2.0 adaptive runtime integrating FeaturePipeline,
 * RegimeDetector, MovementAwareObserver, ModCompatibility, EmbeddiumIntegration,
 * CaieOverheadTracker, and all eight Minecraft-facing adaptive controllers.
 */
final class DiagnosticAdaptiveRuntime {
    private static final long WINDOW = 2_000_000_000L;
    private static final double MAX_CONTINUOUS_INTERVAL_MS = WINDOW / 1_000_000.0;
    // 60 samples at 5 FPS span 11.8 s. Allow some missing or late samples
    // while bounding how long evidence can be carried forward.
    private static final long MAX_WINDOW = 15_000_000_000L;
    private static final String[] CONTEXT_BUCKETS = {
            "p0_e0_s0", "p0_e0_s1", "p0_e1_s0", "p0_e1_s1",
            "p1_e0_s0", "p1_e0_s1", "p1_e1_s0", "p1_e1_s1"
    };
    private final ObservationSource source;
    private final LongSupplier clock;
    private final AdaptiveController controller;
    private final AdaptiveEngine predictor;
    private final PerformanceProfile profile;
    private final double targetFrameMs;
    private final FeaturePipeline featurePipeline = new FeaturePipeline(512);
    private final RegimeDetector regimeDetector = new RegimeDetector();
    private final CaieOverheadTracker overheadTracker = new CaieOverheadTracker();
    private final CaieSafetySupervisor safetySupervisor = new CaieSafetySupervisor();
    private final CamlEngine camlEngine;
    private final CamlPrediction camlPrediction = new CamlPrediction();
    private HardwareCapabilityProfile hardwareProfile;

    private static final boolean TRACE = Boolean.getBoolean("compilium.caie.trace");
    private static int generationSequence;
    private int generation = ++generationSequence;
    private long lastGpuIssue;
    private int gpuCount;
    private double gpuTotal;
    private static final String NO_WORKLOAD_TEXT = "Workload collecting baseline";
    private String workload = NO_WORKLOAD_TEXT;
    private int latestSampleCount;
    private FeaturePipeline.MutableFeatures latestFeatures;
    private RegimeDetector.Status latestRegime = new RegimeDetector.Status(RegimeDetector.Regime.STABLE, false, 0, 0, 0);
    private WorkloadClassifier.Result classification = new WorkloadClassifier.Result(WorkloadClassifier.Kind.UNKNOWN, 0, "no observations");

    private long start, lastObservedAt, gcStart, evidenceAt;
    private String observationStatus = "collecting baseline";
    private volatile double latestMeanMs = Double.NaN;
    private int samples, sequence;
    private double sum, x, y, z, yawDeltaAccum, pitchDeltaAccum;
    private float prevYaw, prevPitch;
    private boolean anchored, throttled, diagnosticAllowed, particlePressure, entityPressure, ambientTickPressure;
    private long particleStart, particleAdmittedStart, ambientTickStart;
    private int entityCount;
    private ModCompatibility.OculusState oculusState = ModCompatibility.OculusState.ABSENT;

    interface ObservationSource {
        double x();
        double y();
        double z();
        float yaw();
        float pitch();
        int entityCount();
        long particleAttempts();
        default long particleAdmitted() { return particleAttempts(); }
        default boolean particleTelemetryAvailable() { return true; }
        int particleBudget();
        long ambientAttempts();
        long gcCount();
        double heapFraction();
        double gpuMs();
        default long gpuIssue(long now) { return now; }
        boolean gpuFreshSince(long windowStart);
    }

    private static final class MinecraftObservations implements ObservationSource {
        private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();

        public double x() { return Minecraft.getInstance().player.getX(); }
        public double y() { return Minecraft.getInstance().player.getY(); }
        public double z() { return Minecraft.getInstance().player.getZ(); }
        public float yaw() { return Minecraft.getInstance().player.getYRot(); }
        public float pitch() { return Minecraft.getInstance().player.getXRot(); }
        public int entityCount() { return Minecraft.getInstance().level.getEntityCount(); }
        public long particleAttempts() { return CosmeticParticleSettings.totalSpawnAttempts(); }
        public long particleAdmitted() { return CosmeticParticleSettings.totalAdmittedSpawns(); }
        public boolean particleTelemetryAvailable() { return true; }
        public int particleBudget() { return CosmeticParticleSettings.budget; }
        public long ambientAttempts() { return AmbientTickBudget.attempts(); }
        public long gpuIssue(long now) { return LwjglGpuTimerTelemetry.issuedAt(); }
        public double gpuMs() { return LwjglGpuTimerTelemetry.latestGpuMs(); }
        public boolean gpuFreshSince(long windowStart) {
            return LwjglGpuTimerTelemetry.hasSampleIssuedSince(windowStart);
        }
        public double heapFraction() {
            Runtime jvm = Runtime.getRuntime();
            long max = jvm.maxMemory();
            return max > 0 ? (double) (jvm.totalMemory() - jvm.freeMemory()) / max : 0.0;
        }
        public long gcCount() {
            long total = 0;
            for (GarbageCollectorMXBean gc : collectors) {
                long count = gc.getCollectionCount();
                if (count < 0) return -1;
                total += count;
            }
            return total;
        }
    }

    DiagnosticAdaptiveRuntime(AdaptiveEngine predictor, CaieLifecycle.Settings settings) {
        this(predictor, settings, new MinecraftObservations(), System::nanoTime, null);
    }

    DiagnosticAdaptiveRuntime(AdaptiveEngine predictor, CaieLifecycle.Settings settings, ObservationSource source,
                              LongSupplier clock, List<AdaptiveController.Action> actions) {
        this.predictor = predictor;
        this.profile = settings.profile();
        this.targetFrameMs = 1000.0 / settings.targetFps();
        this.source = source;
        this.clock = clock;
        this.controller = new AdaptiveController(actions == null ? minecraftActions() : actions, targetFrameMs, profile);
        this.controller.enableLivePolicy();
        this.controller.setSettlingNanos(WINDOW);
        this.camlEngine = new CamlEngine(targetFrameMs, 1);
        // Heuristic classifier outperformed online softmax on axis-aligned rules (1.000 vs 0.714) at ~7x lower latency.
        this.camlEngine.setUseLearnedClassifier(false);
        this.hardwareProfile = HardwareCapabilityProfile.capture(null, false);
    }

    private List<AdaptiveController.Action> minecraftActions() {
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
            public boolean blockEntityPressure() { return false; }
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
            public boolean animationPressure() { return false; }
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

        return actions;
    }

    private boolean eligible(AdaptiveFeatureRegistry.Feature feature, boolean configured, boolean protectedSetting, boolean prerequisites) {
        return AdaptiveFeatureRegistry.eligible(feature, configured, protectedSetting,
                profile.allowsAdaptiveQualityReductions(), prerequisites, oculusState);
    }

    void startContext(ModCompatibility.OculusState shaders) {
        if (oculusState != shaders) {
            camlEngine.onLifecycleEvent(CamlLifecycleEvent.SHADER_CHANGE);
            predictor.clearAdvisory();
        }
        oculusState = shaders;
        hardwareProfile = HardwareCapabilityProfile.capture(null, shaders == ModCompatibility.OculusState.SHADERS_ENABLED);
    }

    void observe(double intervalMs, long now, boolean permitted, ModCompatibility.OculusState shaders) {
        diagnosticAllowed = permitted;
        oculusState = shaders;
        if (!controller.revalidatePermissions(now)) {
            clearObservations(now);
            return;
        }
        boolean validInterval = Double.isFinite(intervalMs) && intervalMs > 0;
        boolean stall = validInterval && intervalMs >= MAX_CONTINUOUS_INTERVAL_MS;
        if ((anchored && (now - lastObservedAt < 0 || now - start > MAX_WINDOW))
                || (stall && (anchored || latestSampleCount > 0))) {
            rejectWindow(now, stall ? "presentation stall" : "window expired");
            return;
        }
        if (!validInterval || stall) {
            return;
        }
        if (!anchored) {
            observationStatus = "collecting baseline";
            featurePipeline.beginWindow();
            gpuCount = 0;
            gpuTotal = 0;
            x = source.x(); y = source.y(); z = source.z();
            prevYaw = source.yaw(); prevPitch = source.pitch();
            yawDeltaAccum = 0.0; pitchDeltaAccum = 0.0;
            start = now;
            gcStart = source.gcCount();
            particleStart = source.particleAttempts();
            particleAdmittedStart = source.particleAdmitted();
            ambientTickStart = source.ambientAttempts();
            entityCount = source.entityCount();
            anchored = true;
        }
        lastObservedAt = now;
        float curYaw = source.yaw(), curPitch = source.pitch();
        yawDeltaAccum += Math.abs(Math.IEEEremainder((double) curYaw - prevYaw, 360.0));
        pitchDeltaAccum += Math.abs(curPitch - prevPitch);
        prevYaw = curYaw;
        prevPitch = curPitch;

        long issue = source.gpuIssue(now);
        if (issue != lastGpuIssue && source.gpuFreshSince(start)) {
            lastGpuIssue = issue;
            double gpu = source.gpuMs();
            if (Double.isFinite(gpu) && gpu > 0) { gpuTotal += gpu; gpuCount++; }
        }
        featurePipeline.recordFrame(intervalMs);
        sum += intervalMs;
        samples++;
        if (!throttled || (++sequence & 3) == 0) {
            long f0 = clock.getAsLong();
            predictor.observeFrame(intervalMs);
            overheadTracker.recordForecast(clock.getAsLong() - f0);
        }
        long elapsed = now - start;
        if (elapsed >= MAX_WINDOW && samples < AdaptiveController.MIN_WINDOW_SAMPLES) {
            rejectWindow(now, "insufficient samples before deadline");
            return;
        }
        if (elapsed >= WINDOW && samples >= AdaptiveController.MIN_WINDOW_SAMPLES) {
            long tickStart = clock.getAsLong();
            long gcEnd = source.gcCount();
            long gcDelta = gcStart < 0 || gcEnd < 0 ? -1 : Math.max(0, gcEnd - gcStart);
            double distMoved = Math.sqrt(Math.pow(source.x() - x, 2) + Math.pow(source.y() - y, 2) + Math.pow(source.z() - z, 2));
            double durationSec = elapsed / 1_000_000_000.0;
            MovementAwareObserver.Assessment motion = MovementAwareObserver.assess(
                    distMoved, yawDeltaAccum, pitchDeltaAccum, durationSec, profile.maxMotionIntensity());

            latestSampleCount = samples;
            double heapFraction = source.heapFraction();

            long particleAttempts = source.particleAttempts() - particleStart;
            long particleAdmitted = source.particleAdmitted() - particleAdmittedStart;
            double particleRate = source.particleTelemetryAvailable() && particleAttempts >= 0
                    ? particleAttempts / durationSec : Double.NaN;
            double admittedParticleRate = source.particleTelemetryAvailable() && particleAdmitted >= 0
                    ? particleAdmitted / durationSec : Double.NaN;
            double equivalentWindows = (double) elapsed / WINDOW;
            particlePressure = Double.isFinite(particleRate)
                    && particleAttempts >= equivalentWindows * Math.max(80L, 20L * source.particleBudget());
            long ambientAttempts = source.ambientAttempts() - ambientTickStart;
            ambientTickPressure = ambientAttempts >= equivalentWindows * 400;
            entityCount = source.entityCount();
            entityPressure = entityCount >= 300;

            boolean shadersActive = oculusState == ModCompatibility.OculusState.SHADERS_ENABLED;
            hardwareProfile = HardwareCapabilityProfile.capture(null, shadersActive);
            long featStart = clock.getAsLong();
            latestFeatures = featurePipeline.extractMutable(
                    targetFrameMs,
                    particleRate,
                    entityCount,
                    0,
                    motion.intensity(),
                    heapFraction,
                    gcDelta,
                    shadersActive,
                    motion.confidenceWeight()
            );
            overheadTracker.recordFeatureExtract(clock.getAsLong() - featStart);

            latestRegime = regimeDetector.observe(latestFeatures.meanMs(), latestFeatures.madMs());
            if (latestRegime.shiftDetected()) {
                predictor.notifyRegimeShift();
            }
            double meanMs = samples == 0 ? Double.NaN : sum / samples;
            this.latestMeanMs = meanMs;
            predictor.observePressureWindow(meanMs, targetFrameMs);
            if (CompiliumConfigService.effectiveOrDefaults().camlEnabled()) {
                double spreadMs = latestFeatures != null ? Math.max(0.0, latestFeatures.p95Ms() - meanMs) : 0.0;
                double entityNorm = Math.min(1.0, entityCount / 1000.0);
                double particleNorm = Double.isFinite(particleRate) ? Math.min(1.0, particleRate / 4000.0) : 0.0;
                double gcProxyMs = gcDelta > 0 ? Math.min(50.0, gcDelta * 5.0) : 0.0;
                boolean camlOk = camlEngine.observeWindowAndPredict(
                        meanMs,
                        latestFeatures != null ? latestFeatures.meanMs() : meanMs,
                        spreadMs,
                        0.0,
                        entityNorm,
                        particleNorm,
                        false,
                        heapFraction,
                        gcProxyMs,
                        shadersActive,
                        0.0,
                        camlPrediction
                );
                if (camlOk && camlPrediction.isValid()) {
                    double advisoryConfidence = camlPrediction.getConfidence();
                    if (!camlPrediction.isInWarmup()
                            && !camlPrediction.isOutlier()
                            && camlPrediction.getCategory() != com.soumyajit.compilium.ml.WorkloadCategory.UNKNOWN
                            && camlPrediction.getCategory() != com.soumyajit.compilium.ml.WorkloadCategory.STABLE
                            && camlPrediction.getCategoryConfidence() >= 0.80) {
                        advisoryConfidence = Math.max(advisoryConfidence, camlPrediction.getCategoryConfidence() * 0.80);
                    }
                    predictor.acceptAdvisory(new AdaptiveAdvisory(
                            camlPrediction.getPredictedTimeMs(),
                            camlPrediction.getPredictedPressureRatio(),
                            advisoryConfidence,
                            camlPrediction.getCategory().name(),
                            !camlPrediction.isInWarmup(),
                            camlPrediction.isOutlier(),
                            true
                    ));
                } else {
                    predictor.clearAdvisory();
                }
            } else {
                predictor.clearAdvisory();
            }
            boolean gpuFresh = gpuCount >= samples * .5 && source.gpuFreshSince(start);
            double gpuMs = gpuFresh ? gpuTotal / gpuCount : Double.NaN;
            evidenceAt = now;
            workload = "Entities " + entityCount + " | particles/s "
                    + (Double.isFinite(admittedParticleRate) ? Long.toString(Math.round(admittedParticleRate)) : "N/A")
                    + (Double.isFinite(particleRate) && particleAttempts > particleAdmitted
                        ? " (att " + Long.toString(Math.round(particleRate)) + ")"
                        : "")
                    + " | shader " + shadersActive + " | GL samples " + gpuCount + "/" + samples;
            classification = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                    latestFeatures.sufficient(),
                    meanMs,
                    targetFrameMs,
                    latestFeatures.stutterRate(),
                    gpuMs,
                    gpuFresh,
                    false,
                    latestRegime.shiftDetected(),
                    0,
                    particleRate,
                    entityCount,
                    heapFraction,
                    gcDelta,
                    shadersActive,
                    latestRegime
            ));
            controller.setBottleneck(classification.kind());

            String bucket = buildContextBucket(particlePressure, entityPressure, shadersActive);
            double p95Ms = latestFeatures != null ? latestFeatures.p95Ms() : meanMs;
            double p99Ms = latestFeatures != null ? latestFeatures.p99Ms() : p95Ms;
            double stutterRate = latestFeatures != null ? latestFeatures.stutterRate() : 0.0;
            boolean gcContaminated = isWindowGcContaminated(gcStart, gcEnd, stutterRate, heapFraction);

            String prevActive = controller.activeActionId();
            long ctrlStart = clock.getAsLong();
            if (safetySupervisor.isTripped() && safetySupervisor.recoverOscillation(now, !requiresRecovery() && controller.activeActionIds().isEmpty()
                    && !gcContaminated && !latestRegime.shiftDetected() && motion.usableForObservation()
                    && Double.isFinite(meanMs) && Double.isFinite(predictor.predictedFrameMs()))) {
                controller.restartObservation(now, "oscillation recovery");
                stopWindow(now);
                return;
            }
            var prior = controller.state();
            long priorRejectedWindows = controller.rejectedObservations();
            if (!safetySupervisor.isTripped()) {
                controller.tick(AdaptiveController.Window.movementAware(
                        bucket,
                        meanMs,
                        samples,
                        start,
                        now,
                        motion.usableForObservation() ? motion.confidenceWeight() : 0.0,
                        gcContaminated,
                        false,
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
            observationStatus = controller.rejectedObservations() > priorRejectedWindows
                    ? (!motion.usableForObservation() ? motion.reason()
                    : gcContaminated ? "GC contaminated window"
                    : latestRegime.shiftDetected() ? "regime transition" : "incomparable window")
                    : "completed window";
            long ctrlEnd = clock.getAsLong();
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
            if (TRACE) System.getLogger("Compilium.CAIE").log(System.Logger.Level.INFO,
                    "caie t=" + now + " gen=" + generation + " from=" + prior + " to=" + controllerStateName()
                    + " eligible=[" + controller.eligibility(now, featurePipeline.latestVector()) + "]"
                    + " action=" + controller.lastAction() + " decision=[" + controller.explanation()
                    + "] rollback=[" + controller.lastRollbackReason() + "] safety=[" + safetyReason()
                    + "] targetMs=" + targetFrameMs + " mean=" + meanMs + " gpu=" + gpuMs
                    + " kind=" + classification.kind() + " evidence=[" + workload + "] lastTrial=" + controller.rewardInputs());
            stopWindow(now);
        }
    }

    /**
     * Treat a window as GC-contaminated only when GC telemetry is unavailable, multiple collections
     * fired in a single window, or a collection coincided with elevated stutter/heap pressure.
     * Single minor GCs during healthy play must not permanently deadlock observation.
     */
    static boolean isWindowGcContaminated(long gcStart, long gcEnd, double stutterRate, double heapFraction) {
        if (gcStart < 0 || gcEnd < 0 || gcEnd < gcStart) {
            return true;
        }
        long delta = gcEnd - gcStart;
        if (delta == 0) {
            return false;
        }
        if (delta >= 2) {
            return true;
        }
        boolean highStutter = Double.isFinite(stutterRate) && stutterRate >= 0.05;
        boolean highHeap = Double.isFinite(heapFraction) && heapFraction >= 0.88;
        return highStutter || highHeap;
    }

    private static String buildContextBucket(boolean particleHigh, boolean entityHigh, boolean shaders) {
        return CONTEXT_BUCKETS[(particleHigh ? 4 : 0) | (entityHigh ? 2 : 0) | (shaders ? 1 : 0)];
    }

    private void rejectWindow(long now, String reason) {
        controller.tick(new AdaptiveController.Window("", Double.NaN, samples, start, now,
                false, false, true, false), now);
        if (controller.state() == AdaptiveController.State.RETAINED) {
            controller.resetForLifecycleTransition(now, "observation expired or interrupted");
        }
        clearObservations(now);
        observationStatus = reason;
    }

    static Map<String, AdaptiveController.Estimate> portableLearning(Map<String, AdaptiveController.Estimate> source) {
        var result = new java.util.HashMap<String, AdaptiveController.Estimate>();
        source.forEach((key, estimate) -> {
            if (key.matches("p[01]_e[01]_s0:.*")) result.put(key, estimate);
        });
        return Map.copyOf(result);
    }

    void invalidate(long now, String reason, boolean freshContext) {
        if ("renderer reload".equals(reason)) {
            controller.restore(portableLearning(controller.snapshot()));
            camlEngine.onLifecycleEvent(CamlLifecycleEvent.RESOURCE_RELOAD);
        } else if ("shader pipeline changed".equals(reason)) {
            camlEngine.onLifecycleEvent(CamlLifecycleEvent.SHADER_CHANGE);
        } else if ("context ended".equals(reason) || "runtime shutdown".equals(reason)) {
            camlEngine.onLifecycleEvent(CamlLifecycleEvent.WORLD_EXIT);
        } else if (freshContext) {
            camlEngine.onLifecycleEvent(CamlLifecycleEvent.RESET);
        }
        predictor.clearAdvisory();
        generation = ++generationSequence;
        if (freshContext) {
            controller.restartObservation(now, reason);
            safetySupervisor.reset();
        } else {
            controller.resetForLifecycleTransition(now, reason);
        }
        clearObservations(now);
        observationStatus = reason;
    }

    private void clearObservations(long now) {
        stopWindow(now);
        featurePipeline.reset();
        predictor.resetObservations();
        regimeDetector.reset();
        particlePressure = false;
        entityPressure = false;
        ambientTickPressure = false;
        sequence = 0;
        predictor.clearAdvisory();
        workload = NO_WORKLOAD_TEXT;
        latestSampleCount = 0;
        latestFeatures = null;
        latestRegime = new RegimeDetector.Status(RegimeDetector.Regime.STABLE, false, 0, 0, 0);
        classification = new WorkloadClassifier.Result(WorkloadClassifier.Kind.UNKNOWN, 0, "no observations");
        latestMeanMs = Double.NaN;
        evidenceAt = 0;
    }

    boolean retryRollback(long now) {
        if (!controller.retryRollback(now)) return false;
        invalidate(now, "rollback recovered", true);
        return true;
    }

    private void stopWindow(long now) {
        anchored = false;
        samples = 0;
        sum = 0;
        start = now;
    }

    String hudDetails() {
        var kind = classification.kind();
        String evidenceAge = latestSampleCount == 0 ? "N/A"
                : Math.max(0L, (clock.getAsLong() - evidenceAt) / 1_000_000_000L) + "s";
        String framesDisplay = samples + "/" + AdaptiveController.MIN_WINDOW_SAMPLES;
        return "Signal " + kind + " " + Math.round(classification.confidence() * 100) + "%"
                + " | " + latestRegime.regime() + " | age " + evidenceAge
                + "\n" + workload
                + "\nWindows " + controller.progress() + " | frames " + framesDisplay + " | gen " + generation
                + " | obs " + observationStatus
                + "\nActive " + activeActionIds() + " | last " + controller.lastAction()
                + " | last decision " + controller.lastDecisionExplanation()
                + "\nRollbacks " + controller.rollbackCount() + " | rejected " + controller.rejectedCount()
                + " | last reversal " + controller.lastRollbackReason();
    }

    String state() { return controller.state() + " [" + controller.activeActionId() + "]: " + controller.explanation(); }
    AdaptiveController.State controllerState() { return controller.state(); }
    double latestMeanMs() { return latestMeanMs; }
    double stutterRate() { return latestFeatures == null ? Double.NaN : latestFeatures.stutterRate(); }
    boolean requiresRecovery() { return controller.state() == AdaptiveController.State.DEGRADED; }
    String controllerStateName() { return safetySupervisor.isTripped() ? "SAFE_FALLBACK" : controller.state().name(); }
    String classification() { return classification.kind() + " (" + latestRegime.regime() + "): " + classification.explanation(); }
    List<String> activeActionIds() { return controller.activeActionIds(); }
    long validObservations() { return controller.validObservations(); }
    long rejectedObservations() { return controller.rejectedObservations(); }
    String lastDecisionExplanation() { return controller.lastDecisionExplanation(); }
    String lastRollbackReason() { return controller.lastRollbackReason(); }
    CaieOverheadTracker.Snapshot overheadSnapshot() { return overheadTracker.snapshot(); }
    int latestSampleCount() { return latestSampleCount; }
    Map<String, AdaptiveController.Estimate> snapshot() { return controller.snapshot(); }
    void restore(Map<String, AdaptiveController.Estimate> values) { controller.restore(values); }
    void resetLearning() {
        controller.resetLearning();
        safetySupervisor.reset();
        camlEngine.onLifecycleEvent(CamlLifecycleEvent.RESET);
        predictor.clearAdvisory();
        predictor.resetPressureState();
    }
    CaieDiagnosticState diagnosticState() { return predictor.diagnosticState(); }
    CamlEngine camlEngine() { return camlEngine; }
    double qualityBudgetUsed() { return controller.activeQualityBudgetUsed(); }
    double maxQualityBudget() { return profile.maxQualityBudget(); }
    boolean safetyTripped() { return safetySupervisor.isTripped(); }
    String safetyReason() { return safetySupervisor.lastSafetyTripReason(); }
    HardwareCapabilityProfile hardwareProfile() { return hardwareProfile; }
}
