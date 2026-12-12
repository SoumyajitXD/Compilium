package com.soumyajit.compilium.jmh;

import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.AdaptiveEngine;
import com.soumyajit.compilium.caie.ContextualBanditPolicy;
import com.soumyajit.compilium.caie.FeaturePipeline;
import com.soumyajit.compilium.caie.FrameForecaster;
import com.soumyajit.compilium.caie.LearningStore;
import com.soumyajit.compilium.compatibility.AdaptiveFeatureRegistry;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityCullingOptimizer;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer.EntityCategory;
import com.soumyajit.compilium.optimization.EntityNameTagOptimizer;
import com.soumyajit.compilium.optimization.FontWidthCache;
import com.soumyajit.compilium.optimization.ParticleProviderOptimizer;
import com.soumyajit.compilium.optimization.TextWidthOptimizer;
import net.minecraft.client.StringSplitter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringDecomposer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

/**
 * Isolated JMH offline performance laboratory for Compilium.
 * Measures algorithm-level ns/op and bytes/op (with {@code -prof gc}), never Minecraft FPS.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 400, timeUnit = TimeUnit.MILLISECONDS)
@Measurement(iterations = 5, time = 400, timeUnit = TimeUnit.MILLISECONDS)
@Fork(3)
public class CompiliumJmhBenchmarks {

    private static final int SEQ_SIZE = 1024;
    private static final int SEQ_MASK = SEQ_SIZE - 1;

    @State(Scope.Thread)
    public static class ParticleProviderState {
        @Param({"skewed", "mixed"})
        public String pattern;

        final ParticleProviderOptimizer<Object, Object> optimizer = new ParticleProviderOptimizer<>();
        final Map<String, Object> baselineRegistryMap = new HashMap<>(64);
        final Object[] types = new Object[32];
        final String[] registryKeys = new String[32];
        final Object[] sequenceTypes = new Object[SEQ_SIZE];
        final String[] sequenceKeys = new String[SEQ_SIZE];
        int idx;

        @Setup(Level.Trial)
        public void setup() {
            ParticleProviderOptimizer.setEnabled(true);
            optimizer.invalidate();
            optimizer.resetStats();
            baselineRegistryMap.clear();

            for (int i = 0; i < types.length; i++) {
                types[i] = new Object();
                registryKeys[i] = "minecraft:particle_" + i;
                Object provider = "Provider_" + i;
                baselineRegistryMap.put(registryKeys[i], provider);
                if (i < types.length - 1) {
                    optimizer.putFast(types[i], provider);
                }
            }

            SplittableRandom rng = new SplittableRandom(101L);
            boolean skewed = "skewed".equals(pattern);
            for (int i = 0; i < SEQ_SIZE; i++) {
                int slot = (skewed && rng.nextDouble() < 0.85D) ? 0 : rng.nextInt(types.length);
                sequenceTypes[i] = types[slot];
                sequenceKeys[i] = registryKeys[slot];
            }
            idx = 0;
        }
    }

    @State(Scope.Thread)
    public static class FontWidthState {
        @Param({"0.95", "0.50"})
        public double hitRate;

        final FontWidthCache fontCache = new FontWidthCache();
        final String[] sequence = new String[SEQ_SIZE];
        int idx;

        @Setup(Level.Trial)
        public void setup() {
            FontWidthCache.setEnabled(true);
            fontCache.invalidate();
            fontCache.resetStats();

            String[] hotStrings = new String[64];
            for (int i = 0; i < hotStrings.length; i++) {
                String label = "HUD_" + i + ": FPS=" + (60 + i) + " XYZ=" + (i * 16) + "/64/" + (-i * 8);
                hotStrings[i] = label;
                fontCache.put(label, computeFallbackWidth(label));
            }

            String[] missStrings = new String[256];
            for (int i = 0; i < missStrings.length; i++) {
                missStrings[i] = "<Player" + i + "> dynamic chat message #" + (i * 31);
            }

            SplittableRandom rng = new SplittableRandom(303L);
            for (int i = 0; i < SEQ_SIZE; i++) {
                if (rng.nextDouble() < hitRate) {
                    sequence[i] = hotStrings[rng.nextInt(hotStrings.length)];
                } else {
                    sequence[i] = missStrings[rng.nextInt(missStrings.length)];
                }
            }
            idx = 0;
        }
    }

    @State(Scope.Thread)
    public static class TextWidthState {
        final StringSplitter.WidthProvider widthProvider = (cp, style) -> (cp == ' ') ? 4.0F : 6.0F;
        final String[] lines = new String[SEQ_SIZE];
        int idx;

        @Setup(Level.Trial)
        public void setup() {
            TextWidthOptimizer.setEnabled(true);
            TextWidthOptimizer.setExtendedEnabled(true);
            TextWidthOptimizer.resetCounters();

            SplittableRandom rng = new SplittableRandom(355L);
            for (int i = 0; i < SEQ_SIZE; i++) {
                if ((i & 3) == 0) {
                    lines[i] = "§a[Compilium] §fFPS: " + (50 + rng.nextInt(90)) + " | Entities: " + (20 + rng.nextInt(120));
                } else {
                    lines[i] = "<Player" + (i & 31) + "> Checking chunk coordinates (" + rng.nextInt(1000) + ", 64, " + rng.nextInt(1000) + ")";
                }
            }
            idx = 0;
        }
    }

    @State(Scope.Thread)
    public static class NameTagState {
        final Component[] components = new Component[SEQ_SIZE];
        int idx;

        @Setup(Level.Trial)
        public void setup() {
            EntityNameTagOptimizer.setEnabled(true);
            SplittableRandom rng = new SplittableRandom(377L);
            for (int i = 0; i < SEQ_SIZE; i++) {
                double roll = rng.nextDouble();
                if (roll < 0.05D) {
                    components[i] = Component.literal("deadmau5");
                } else if (roll < 0.15D) {
                    components[i] = Component.literal("deadmau").append("6");
                } else {
                    components[i] = Component.literal("Player_" + (i & 63));
                }
            }
            idx = 0;
        }
    }

    @State(Scope.Thread)
    public static class CullingAndDistanceState {
        final AABB[] boxes = new AABB[SEQ_SIZE];
        final BlockPos[] blockPositions = new BlockPos[SEQ_SIZE];
        final double camX = 128.5D;
        final double camY = 70.0D;
        final double camZ = -64.5D;
        final Vec3 cameraVec = new Vec3(camX, camY, camZ);
        int idx;

        @Setup(Level.Trial)
        public void setup() {
            EntityCullingOptimizer.setEnabled(true);
            BlockEntityDistanceOptimizer.setEnabled(true);
            BlockEntityDistanceOptimizer.resetDistanceScale();

            SplittableRandom rng = new SplittableRandom(404L);
            for (int i = 0; i < SEQ_SIZE; i++) {
                double x = rng.nextDouble(-200.0D, 200.0D);
                double y = rng.nextDouble(0.0D, 128.0D);
                double z = rng.nextDouble(-200.0D, 200.0D);
                boxes[i] = new AABB(x, y, z, x + 0.8D, y + 1.8D, z + 0.8D);

                int dx = rng.nextInt(-96, 97);
                int dy = rng.nextInt(-32, 33);
                int dz = rng.nextInt(-96, 97);
                blockPositions[i] = new BlockPos((int) camX + dx, (int) camY + dy, (int) camZ + dz);
            }
            idx = 0;
        }
    }

    @State(Scope.Thread)
    public static class CaieState {
        final FrameForecaster forecaster = new FrameForecaster();
        final FeaturePipeline pipeline = new FeaturePipeline(256);
        final ContextualBanditPolicy bandit = new ContextualBanditPolicy();
        final ContextualBanditPolicy.ActionCandidate candidate =
                new ContextualBanditPolicy.ActionCandidate("ambient_particle_budget", 0.30D, 0.05D, true);
        final AdaptiveEngine engine = new AdaptiveEngine();
        final double[] featureVector = new double[FeaturePipeline.FEATURE_COUNT];
        AdaptiveController controller;
        Map<String, AdaptiveController.Estimate> snapshot32;
        Path tempFile;
        long controllerNow = 10_000_000_000L;
        int step;

        @Setup(Level.Trial)
        public void setup() throws Exception {
            for (int i = 0; i < 128; i++) {
                double ms = 16.0D + (i % 7) * 0.4D;
                forecaster.observe(ms);
                pipeline.recordFrame(ms);
                engine.observeFrame(ms);
            }
            FeaturePipeline.MutableFeatures mf = pipeline.extractMutable(16.67D, 45.0D, 40, 10, 0.2D, 0.5D, 0L, false, 0.85D);
            System.arraycopy(mf.normalizedVector(), 0, featureVector, 0, FeaturePipeline.FEATURE_COUNT);

            bandit.recordOutcome("p1_e0_s0", "ambient_particle_budget", 2.5D, featureVector);

            Map<String, AdaptiveController.Estimate> map32 = new LinkedHashMap<>(32);
            for (int i = 0; i < 32; i++) {
                map32.put(
                        "p1_e" + (i & 3) + "_s" + (i >> 2) + ":action_" + i,
                        new AdaptiveController.Estimate(10 + i, 1.5D + i * 0.05D, 0.8D + i * 0.02D)
                );
            }
            snapshot32 = Map.copyOf(map32);
            tempFile = Files.createTempFile("compilium-jmh-", ".dat");

            controller = new AdaptiveController(
                    List.of(
                            new NoOpAction("particle_budget", "particles", 0.20D, 0.05D, 1),
                            new NoOpAction("entity_cull", "entities", 0.25D, 0.05D, 1),
                            new NoOpAction("be_distance", "block_entities", 0.30D, 0.05D, 1)
                    ),
                    16.67D,
                    PerformanceProfile.BALANCED
            );
        }

        @TearDown(Level.Trial)
        public void tearDown() throws Exception {
            if (tempFile != null) {
                Files.deleteIfExists(tempFile);
            }
        }
    }

    @State(Scope.Thread)
    public static class VisibilityPolicyState {
        @Param({"true", "false"})
        public boolean enabled;

        final EntityCategory[] categories = new EntityCategory[SEQ_SIZE];
        final ResourceLocation[] entityIds = new ResourceLocation[SEQ_SIZE];
        final boolean[] exemptFlags = new boolean[SEQ_SIZE];
        final double[] distSqValues = new double[SEQ_SIZE];
        final BlockPos[] blockPositions = new BlockPos[SEQ_SIZE];
        final ResourceLocation[] blockEntityIds = new ResourceLocation[SEQ_SIZE];
        final double camX = 128.5D;
        final double camY = 70.0D;
        final double camZ = -64.5D;
        int idx;

        @Setup(Level.Trial)
        public void setup() {
            EntityDistanceOptimizer.resetAll();
            EntityDistanceOptimizer.setFeatureEnabled(enabled);
            EntityDistanceOptimizer.setHostileScale(0.75D);
            EntityDistanceOptimizer.setCategoryScale(EntityCategory.AMBIENT, 0.50D);
            EntityDistanceOptimizer.setCategoryScale(EntityCategory.ITEM, 0.60D);
            EntityDistanceOptimizer.setExemptions(List.of("minecraft:armor_stand", "examplemod:*"));

            BlockEntityDistanceOptimizer.setEnabled(enabled);
            BlockEntityDistanceOptimizer.setDistanceScale(0.80D);
            BlockEntityDistanceOptimizer.setManualDistanceCap(48);
            BlockEntityDistanceOptimizer.setExemptions(List.of("minecraft:beacon", "create:*"));

            EntityCategory[] allCategories = EntityCategory.values();
            ResourceLocation[] entityPool = {
                    ResourceLocation.tryParse("minecraft:zombie"),
                    ResourceLocation.tryParse("minecraft:cow"),
                    ResourceLocation.tryParse("minecraft:armor_stand"),
                    ResourceLocation.tryParse("examplemod:guard"),
                    ResourceLocation.tryParse("minecraft:skeleton"),
                    ResourceLocation.tryParse("minecraft:item")
            };
            ResourceLocation[] blockPool = {
                    ResourceLocation.tryParse("minecraft:chest"),
                    ResourceLocation.tryParse("minecraft:beacon"),
                    ResourceLocation.tryParse("create:cogwheel"),
                    ResourceLocation.tryParse("minecraft:furnace")
            };

            SplittableRandom rng = new SplittableRandom(1207L);
            for (int i = 0; i < SEQ_SIZE; i++) {
                categories[i] = allCategories[i % allCategories.length];
                entityIds[i] = entityPool[rng.nextInt(entityPool.length)];
                exemptFlags[i] = (i & 7) == 0;
                double dist = 8.0D + rng.nextDouble(0.0D, 96.0D);
                distSqValues[i] = dist * dist;
                blockPositions[i] = new BlockPos(
                        (int) camX + rng.nextInt(-80, 81),
                        (int) camY + rng.nextInt(-24, 25),
                        (int) camZ + rng.nextInt(-80, 81)
                );
                blockEntityIds[i] = blockPool[rng.nextInt(blockPool.length)];
            }
            idx = 0;
        }
    }

    @State(Scope.Thread)
    public static class CompatibilityState {
        final AdaptiveFeatureRegistry.Feature[] features = AdaptiveFeatureRegistry.Feature.values();
        final ModCompatibility.OculusState[] oculusStates = ModCompatibility.OculusState.values();
        int idx;
    }

    private record NoOpAction(String id, String conflictGroup, double qualityCost, double switchingCost, int levelRank)
            implements AdaptiveController.Action {
        @Override
        public boolean permitted() { return true; }

        @Override
        public boolean apply() { return true; }

        @Override
        public void rollback() { }
    }

    private static int computeFallbackWidth(String text) {
        int width = 0;
        for (int i = 0, len = text.length(); i < len; i++) {
            width += (text.charAt(i) == ' ') ? 4 : 6;
        }
        return width;
    }

    // -------------------------------------------------------------------------
    // 1. ParticleProviderOptimizer (getFast / putFast vs baseline Map)
    // -------------------------------------------------------------------------

    @Benchmark
    public Object particleProviderBaselineMap(ParticleProviderState s) {
        int i = s.idx++ & SEQ_MASK;
        return s.baselineRegistryMap.get(s.sequenceKeys[i]);
    }

    @Benchmark
    public Object particleProviderGetFast(ParticleProviderState s) {
        int i = s.idx++ & SEQ_MASK;
        Object type = s.sequenceTypes[i];
        Object cached = s.optimizer.getFast(type);
        if (cached == null) {
            cached = s.baselineRegistryMap.get(s.sequenceKeys[i]);
            s.optimizer.putFast(type, cached);
        }
        return cached;
    }

    // -------------------------------------------------------------------------
    // 2. EntityCullingOptimizer & BlockEntityDistanceOptimizer
    // -------------------------------------------------------------------------

    @Benchmark
    public void entityCullingBaseline(CullingAndDistanceState s, Blackhole bh) {
        AABB box = s.boxes[s.idx++ & SEQ_MASK];
        AABB inflated = box.inflate(0.5D);
        boolean fallback = inflated.hasNaN() || inflated.getSize() == 0.0D;
        bh.consume(inflated);
        bh.consume(fallback);
    }

    @Benchmark
    public void entityCullingNoAlloc(CullingAndDistanceState s, Blackhole bh) {
        AABB box = s.boxes[s.idx++ & SEQ_MASK];
        double minX = box.minX - 0.5D;
        double minY = box.minY - 0.5D;
        double minZ = box.minZ - 0.5D;
        double maxX = box.maxX + 0.5D;
        double maxY = box.maxY + 0.5D;
        double maxZ = box.maxZ + 0.5D;
        boolean fallback = EntityCullingOptimizer.needsFallbackBox(minX, minY, minZ, maxX, maxY, maxZ);
        bh.consume(minX);
        bh.consume(minY);
        bh.consume(minZ);
        bh.consume(maxX);
        bh.consume(maxY);
        bh.consume(maxZ);
        bh.consume(fallback);
    }

    @Benchmark
    public boolean blockEntityDistanceBaseline(CullingAndDistanceState s) {
        BlockPos pos = s.blockPositions[s.idx++ & SEQ_MASK];
        return Vec3.atCenterOf(pos).closerThan(s.cameraVec, 64.0D);
    }

    @Benchmark
    public boolean blockEntityDistanceNoAlloc(CullingAndDistanceState s) {
        BlockPos pos = s.blockPositions[s.idx++ & SEQ_MASK];
        return BlockEntityDistanceOptimizer.isWithinDistance(
                pos.getX(), pos.getY(), pos.getZ(),
                s.camX, s.camY, s.camZ, 64);
    }

    // -------------------------------------------------------------------------
    // 3. FontWidthCache (64-string HUD/chat distribution)
    // -------------------------------------------------------------------------

    @Benchmark
    public int fontWidthBaselineCompute(FontWidthState s) {
        String key = s.sequence[s.idx++ & SEQ_MASK];
        return computeFallbackWidth(key);
    }

    @Benchmark
    public int fontWidthCacheLookup(FontWidthState s) {
        String key = s.sequence[s.idx++ & SEQ_MASK];
        int width = s.fontCache.get(key);
        if (width < 0) {
            width = computeFallbackWidth(key);
        }
        return width;
    }

    // -------------------------------------------------------------------------
    // 4. TextWidthOptimizer (WidthSink, TailSink, StyleAtWidthSink)
    // -------------------------------------------------------------------------

    @Benchmark
    public float textWidthSink(TextWidthState s) {
        String line = s.lines[s.idx++ & SEQ_MASK];
        TextWidthOptimizer.WidthSink sink = TextWidthOptimizer.borrow(s.widthProvider);
        try {
            sink.begin(s.widthProvider);
            StringDecomposer.iterateFormatted(line, Style.EMPTY, sink);
            return sink.end();
        } finally {
            sink.resetIfInUse();
        }
    }

    @Benchmark
    public int textTailSink(TextWidthState s) {
        String line = s.lines[s.idx++ & SEQ_MASK];
        TextWidthOptimizer.TailSink sink = TextWidthOptimizer.borrowTail(s.widthProvider);
        try {
            sink.begin(s.widthProvider, 80, line.length());
            StringDecomposer.iterateFormatted(line, Style.EMPTY, sink);
            return sink.end();
        } finally {
            sink.resetIfInUse();
        }
    }

    @Benchmark
    public Style textStyleSink(TextWidthState s) {
        String line = s.lines[s.idx++ & SEQ_MASK];
        TextWidthOptimizer.StyleAtWidthSink sink = TextWidthOptimizer.borrowStyle(s.widthProvider);
        try {
            sink.begin(s.widthProvider, 80);
            StringDecomposer.iterateFormatted(line, Style.EMPTY, sink);
            return sink.end();
        } finally {
            sink.resetIfInUse();
        }
    }

    // -------------------------------------------------------------------------
    // 5. EntityNameTagOptimizer (isDeadmau5 vs Component.getString StringBuilder)
    // -------------------------------------------------------------------------

    @Benchmark
    public boolean entityNameTagBaseline(NameTagState s) {
        Component component = s.components[s.idx++ & SEQ_MASK];
        return "deadmau5".equals(component.getString());
    }

    @Benchmark
    public boolean entityNameTagNoAlloc(NameTagState s) {
        Component component = s.components[s.idx++ & SEQ_MASK];
        return EntityNameTagOptimizer.isDeadmau5(component);
    }

    // -------------------------------------------------------------------------
    // 6. CAIE 2.0 Overhead
    // -------------------------------------------------------------------------

    @Benchmark
    public FeaturePipeline.Features featurePipelineExtractAlloc(CaieState s) {
        return s.pipeline.extract(16.67D, 45.0D, 40, 10, 0.2D, 0.5D, 0L, false, 0.85D);
    }

    @Benchmark
    public FeaturePipeline.MutableFeatures featurePipelineExtractMutable(CaieState s) {
        return s.pipeline.extractMutable(16.67D, 45.0D, 40, 10, 0.2D, 0.5D, 0L, false, 0.85D);
    }

    @Benchmark
    public boolean forecasterObserve(CaieState s) {
        return s.forecaster.observe(15.5D + (s.step++ & 7) * 0.3D);
    }

    @Benchmark
    public ContextualBanditPolicy.ActionScore banditScoreAlloc(CaieState s) {
        return s.bandit.score("p1_e0_s0", s.candidate, 0.25D, 0.60D, true);
    }

    @Benchmark
    public double banditScoreNoAlloc(CaieState s) {
        return s.bandit.scoreNetUtility("p1_e0_s0", s.candidate, s.featureVector, 0.25D, 0.60D, true);
    }

    @Benchmark
    public double banditScoreAndUpdate(CaieState s) {
        double score = s.bandit.scoreNetUtility("p1_e0_s0", s.candidate, s.featureVector, 0.25D, 0.60D, true);
        s.bandit.recordOutcome("p1_e0_s0", "ambient_particle_budget", 2.0D + (s.step++ & 3) * 0.1D, s.featureVector);
        return score;
    }

    @Benchmark
    public void arbiterAndControllerTick(CaieState s, Blackhole bh) {
        long end = s.controllerNow;
        long start = end - 1_500_000_000L;
        s.controllerNow += 2_000_000_000L;
        double ms = 21.0D + (s.step++ & 3) * 0.2D;
        AdaptiveController.Window window = new AdaptiveController.Window(
                "p1_e0_s0", ms, 60, start, end, false, false, false, false);
        s.controller.tick(window, s.featureVector, end);
        bh.consume(s.controller.state());
    }

    @Benchmark
    public Map<String, AdaptiveController.Estimate> learningStoreSaveLoad32(CaieState s) throws Exception {
        LearningStore.save(s.tempFile, "jmh-fp", s.snapshot32);
        return LearningStore.load(s.tempFile, "jmh-fp");
    }

    // -------------------------------------------------------------------------
    // 7. Dev.12 Entity / BlockEntity Visibility, Exemptions, Compatibility & Overhead
    // -------------------------------------------------------------------------

    @Benchmark
    public boolean entityVisibilityPolicyEvaluate(VisibilityPolicyState s) {
        int i = s.idx++ & SEQ_MASK;
        return EntityDistanceOptimizer.evaluatePolicy(
                true, s.categories[i], false, s.exemptFlags[i], s.distSqValues[i], 64.0D);
    }

    @Benchmark
    public double entityCategoryScaleLookup(VisibilityPolicyState s) {
        int i = s.idx++ & SEQ_MASK;
        return EntityDistanceOptimizer.effectiveCategoryScale(s.categories[i]);
    }

    @Benchmark
    public boolean entityRegistryExemptionLookup(VisibilityPolicyState s) {
        int i = s.idx++ & SEQ_MASK;
        return EntityDistanceOptimizer.isExempt(s.entityIds[i]);
    }

    @Benchmark
    public boolean blockEntityVisibilityControl(VisibilityPolicyState s) {
        int i = s.idx++ & SEQ_MASK;
        BlockPos pos = s.blockPositions[i];
        return BlockEntityDistanceOptimizer.isEnabled()
                && !BlockEntityDistanceOptimizer.isExempt(s.blockEntityIds[i])
                && BlockEntityDistanceOptimizer.isWithinDistance(
                        pos.getX(), pos.getY(), pos.getZ(), s.camX, s.camY, s.camZ, 64);
    }

    @Benchmark
    public boolean compatibilityEligibleCheck(CompatibilityState s) {
        int i = s.idx++;
        return AdaptiveFeatureRegistry.eligible(
                s.features[i % s.features.length],
                true, false, true, true,
                s.oculusStates[i % s.oculusStates.length]);
    }

    @Benchmark
    public boolean compatibilityDisabledOverhead(CompatibilityState s) {
        int i = s.idx++;
        return AdaptiveFeatureRegistry.eligible(
                s.features[i % s.features.length],
                false, false, true, true,
                s.oculusStates[i % s.oculusStates.length]);
    }

    @Benchmark
    public boolean modCompatibilityShaderGate(CompatibilityState s) {
        ModCompatibility.OculusState st = s.oculusStates[s.idx++ % s.oculusStates.length];
        return ModCompatibility.canAdjustEntityDistance(st)
                && ModCompatibility.canAdjustBlockEntityDistance(st);
    }

    @Benchmark
    public boolean adaptiveControllerRevalidatePermissions(CaieState s) {
        return s.controller.revalidatePermissions(s.controllerNow);
    }

    @Benchmark
    public double adaptiveEngineObserveAndPredict(CaieState s) {
        s.engine.observeFrame(15.5D + (s.step++ & 7) * 0.3D);
        return s.engine.predictedFrameMs();
    }
}
