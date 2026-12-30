package com.soumyajit.compilium.optimization;

import net.minecraft.client.StringSplitter;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class NewOptimizationsTest {

    @AfterEach
    void resetStaticState() {
        ParticleProviderOptimizer.setEnabled(false);
        BlockEntityDistanceOptimizer.setEnabled(false);
        BlockEntityDistanceOptimizer.resetDistanceScale();
        BlockEntityDistanceOptimizer.setManualDistanceCap(0);
        BlockEntityDistanceOptimizer.resetCounters();
        TextWidthOptimizer.setEnabled(false);
        TextWidthOptimizer.setExtendedEnabled(false);
        TextWidthOptimizer.resetCounters();
        EntityNameTagOptimizer.setEnabled(false);
        EntityDistanceOptimizer.resetDistanceScale();
        EntityDistanceOptimizer.setManualScale(1.0);
        EntityShadowOptimizer.reset();
        TextureAnimationThrottler.reset();
        AmbientTickBudget.reset();
        FontWidthCache.setEnabled(false);
    }

    // --- ParticleProviderOptimizer ---

    @Test
    void particleProviderCachesHitsAndMissesWhenEnabled() {
        ParticleProviderOptimizer<String, String> optimizer = new ParticleProviderOptimizer<>();
        ParticleProviderOptimizer.setEnabled(true);
        AtomicInteger resolverCalls = new AtomicInteger();

        String first = optimizer.getOrResolve("flame", k -> {
            resolverCalls.incrementAndGet();
            return "FlameProvider";
        });
        String second = optimizer.getOrResolve("flame", k -> {
            resolverCalls.incrementAndGet();
            return "Other";
        });
        String third = optimizer.getOrResolve("smoke", k -> {
            resolverCalls.incrementAndGet();
            return "SmokeProvider";
        });
        String fourth = optimizer.getOrResolve("flame", k -> {
            resolverCalls.incrementAndGet();
            return "Other";
        });

        assertEquals("FlameProvider", first);
        assertEquals("FlameProvider", second);
        assertEquals("SmokeProvider", third);
        assertEquals("FlameProvider", fourth);
        assertEquals(2, resolverCalls.get());
        assertEquals(2, optimizer.hits());
        assertEquals(2, optimizer.misses());
        assertEquals(2, optimizer.size());
    }

    @Test
    void particleProviderFastLookupAndPutFastWorkWithSentinel() {
        ParticleProviderOptimizer<String, String> optimizer = new ParticleProviderOptimizer<>();
        ParticleProviderOptimizer.setEnabled(true);

        assertNull(optimizer.getFast("portal"));
        assertEquals(1, optimizer.misses());

        optimizer.putFast("portal", "PortalProvider");
        assertEquals("PortalProvider", optimizer.getFast("portal"));
        assertEquals(1, optimizer.hits());

        optimizer.putFast("absent", null);
        assertSame(ParticleProviderOptimizer.MISSING, optimizer.getFast("absent"));
        assertEquals(2, optimizer.hits());
    }

    @Test
    void particleProviderCachesNullSentinelWithoutReinvokingResolver() {
        ParticleProviderOptimizer<String, String> optimizer = new ParticleProviderOptimizer<>();
        ParticleProviderOptimizer.setEnabled(true);
        AtomicInteger resolverCalls = new AtomicInteger();

        assertNull(optimizer.getOrResolve("missing_particle", k -> {
            resolverCalls.incrementAndGet();
            return null;
        }));
        assertNull(optimizer.getOrResolve("missing_particle", k -> {
            resolverCalls.incrementAndGet();
            return "ShouldNotBeCalled";
        }));

        assertEquals(1, resolverCalls.get());
        assertEquals(1, optimizer.hits());
        assertEquals(1, optimizer.misses());
    }

    @Test
    void particleProviderInvalidateClearsCacheAndMruSlot() {
        ParticleProviderOptimizer<String, String> optimizer = new ParticleProviderOptimizer<>();
        ParticleProviderOptimizer.setEnabled(true);
        AtomicInteger resolverCalls = new AtomicInteger();

        optimizer.getOrResolve("drip", k -> {
            resolverCalls.incrementAndGet();
            return "Drip1";
        });
        optimizer.invalidate();
        assertEquals(0, optimizer.size());

        String reloaded = optimizer.getOrResolve("drip", k -> {
            resolverCalls.incrementAndGet();
            return "Drip2";
        });
        assertEquals("Drip2", reloaded);
        assertEquals(2, resolverCalls.get());
    }

    @Test
    void particleProviderBypassesCacheWhenDisabledOrNullType() {
        ParticleProviderOptimizer<String, String> optimizer = new ParticleProviderOptimizer<>();
        AtomicInteger resolverCalls = new AtomicInteger();

        assertEquals("A", optimizer.getOrResolve("a", k -> {
            resolverCalls.incrementAndGet();
            return "A";
        }));
        assertEquals("A", optimizer.getOrResolve("a", k -> {
            resolverCalls.incrementAndGet();
            return "A";
        }));
        assertEquals(2, resolverCalls.get());
        assertEquals(0, optimizer.hits());
        assertEquals(0, optimizer.misses());

        ParticleProviderOptimizer.setEnabled(true);
        assertNull(optimizer.getOrResolve(null, k -> {
            resolverCalls.incrementAndGet();
            return null;
        }));
        assertEquals(3, resolverCalls.get());
        assertEquals(0, optimizer.size());
    }

    // --- BlockEntityDistanceOptimizer ---

    interface CustomDistanceRenderer extends BlockEntityRenderer<BlockEntity> {
        @Override default boolean shouldRender(BlockEntity entity, Vec3 camera) { return true; }
    }
    interface InheritedCustomDistanceRenderer extends CustomDistanceRenderer { }
    abstract static class VanillaDistanceRenderer implements BlockEntityRenderer<BlockEntity> { }
    abstract static class ModdedDistanceRenderer implements InheritedCustomDistanceRenderer { }
    abstract static class DerivedModdedDistanceRenderer extends ModdedDistanceRenderer { }

    @Test
    void blockEntityFastPathRespectsInheritedInterfaceOverrides() {
        assertTrue(BlockEntityDistanceOptimizer.usesDefaultShouldRender(VanillaDistanceRenderer.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(ModdedDistanceRenderer.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(DerivedModdedDistanceRenderer.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(String.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(null));
    }

    @Test
    void manualBlockEntityCapCombinesWithAdaptiveScaleAndCanBeDisabled() {
        BlockEntityDistanceOptimizer.setManualDistanceCap(32);
        assertFalse(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 40.5, 0.5, 0.5, 128));
        assertTrue(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 30.5, 0.5, 0.5, 128));
        BlockEntityDistanceOptimizer.setDistanceScale(0.25);
        assertFalse(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 20.5, 0.5, 0.5, 64));
        BlockEntityDistanceOptimizer.resetDistanceScale();
        BlockEntityDistanceOptimizer.setManualDistanceCap(0);
        assertTrue(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 40.5, 0.5, 0.5, 128));
    }

    @Test
    void manualBlockEntityCapIsRevokedAndRestoredOnShaderTransitions() {
        for (var state : ModCompatibility.OculusState.values()) {
            BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(32,
                    ModCompatibility.canAdjustBlockEntityDistance(state));
            boolean allowed = state == ModCompatibility.OculusState.ABSENT
                    || state == ModCompatibility.OculusState.SHADERS_DISABLED;
            assertEquals(allowed ? 32 : 0, BlockEntityDistanceOptimizer.manualDistanceCap(), state.name());
        }
        BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(32, false);
        BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(32, true);
        assertEquals(32, BlockEntityDistanceOptimizer.manualDistanceCap());
    }

    @Test
    void manualEntityScaleSurvivesAdaptiveReset() {
        EntityDistanceOptimizer.setManualScale(0.8);
        EntityDistanceOptimizer.setDistanceScale(0.5);
        assertEquals(0.5, EntityDistanceOptimizer.effectiveScale());
        EntityDistanceOptimizer.resetDistanceScale();
        assertEquals(0.8, EntityDistanceOptimizer.effectiveScale());
        EntityDistanceOptimizer.setManualScale(Double.NaN);
        assertEquals(1.0, EntityDistanceOptimizer.effectiveScale());
    }

    @Test
    void blockEntityDistanceMatchesVanillaCloserThanAcross250Positions() {
        BlockEntityDistanceOptimizer.resetDistanceScale();
        Random rng = new Random(20261206L);

        // Exact boundary check: center is (0.5, 0.5, 0.5), camera at (16.5, 0.5, 0.5), viewDist=16 -> dist == viewDist (false)
        Vec3 boundaryCam = new Vec3(16.5, 0.5, 0.5);
        BlockPos origin = new BlockPos(0, 0, 0);
        assertEquals(
                Vec3.atCenterOf(origin).closerThan(boundaryCam, 16),
                BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, boundaryCam.x, boundaryCam.y, boundaryCam.z, 16)
        );
        assertFalse(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, boundaryCam.x, boundaryCam.y, boundaryCam.z, 16));

        for (int i = 0; i < 250; i++) {
            int bx = rng.nextInt(400) - 200;
            int by = rng.nextInt(256) - 64;
            int bz = rng.nextInt(400) - 200;
            double camX = (rng.nextDouble() - 0.5) * 400.0;
            double camY = (rng.nextDouble() - 0.5) * 256.0;
            double camZ = (rng.nextDouble() - 0.5) * 400.0;
            int viewDist = 1 + rng.nextInt(128);

            Vec3 cam = new Vec3(camX, camY, camZ);
            boolean expected = Vec3.atCenterOf(new BlockPos(bx, by, bz)).closerThan(cam, viewDist);
            boolean actual = BlockEntityDistanceOptimizer.isWithinDistance(bx, by, bz, camX, camY, camZ, viewDist);
            assertEquals(expected, actual, "Mismatch at case " + i);
        }
    }

    @Test
    void blockEntityDistanceScaleClampsBetweenQuarterAndOne() {
        BlockEntityDistanceOptimizer.setDistanceScale(0.05);
        assertEquals(0.25, BlockEntityDistanceOptimizer.distanceScale(), 1e-9);

        BlockEntityDistanceOptimizer.setDistanceScale(2.5);
        assertEquals(1.0, BlockEntityDistanceOptimizer.distanceScale(), 1e-9);

        BlockEntityDistanceOptimizer.setDistanceScale(0.5);
        assertEquals(0.5, BlockEntityDistanceOptimizer.distanceScale(), 1e-9);
        // At 0.5 scale and viewDist=64, effective distance is 32. Center (0.5,0.5,0.5) vs cam (40.5,0.5,0.5) is 40 blocks away -> false.
        assertFalse(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 40.5, 0.5, 0.5, 64));
        // Center vs cam (20.5,0.5,0.5) is 20 blocks away -> true.
        assertTrue(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 20.5, 0.5, 0.5, 64));
    }

    @Test
    void blockEntityDistanceScaleHandlesNanAndReset() {
        BlockEntityDistanceOptimizer.setDistanceScale(0.5);
        BlockEntityDistanceOptimizer.setDistanceScale(Double.NaN);
        assertEquals(1.0, BlockEntityDistanceOptimizer.distanceScale(), 1e-9);

        BlockEntityDistanceOptimizer.setDistanceScale(0.4);
        BlockEntityDistanceOptimizer.resetDistanceScale();
        assertEquals(1.0, BlockEntityDistanceOptimizer.distanceScale(), 1e-9);
    }

    @Test
    void blockEntityDistanceReturnsFalseWhenViewDistanceNonPositive() {
        assertFalse(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 0.5, 0.5, 0.5, 0));
        assertFalse(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 0.5, 0.5, 0.5, -16));
    }

    // --- TextWidthOptimizer ---

    @Test
    void textWidthSinkAccumulatesWidthsAndResetsOnEnd() {
        StringSplitter.WidthProvider provider = (cp, style) -> cp == 'W' ? 8.5F : 4.0F;
        TextWidthOptimizer.WidthSink sink = TextWidthOptimizer.borrow(provider);
        assertNotNull(sink);

        sink.begin(provider);
        assertTrue(sink.accept(0, Style.EMPTY, 'A'));
        assertTrue(sink.accept(1, Style.EMPTY, 'W'));
        assertTrue(sink.accept(2, Style.EMPTY, 'B'));
        float firstTotal = sink.end();
        assertEquals(16.5F, firstTotal, 1e-5F);

        TextWidthOptimizer.WidthSink reused = TextWidthOptimizer.borrow(provider);
        assertSame(sink, reused);
        reused.begin(provider);
        assertTrue(reused.accept(0, Style.EMPTY, 'A'));
        assertEquals(4.0F, reused.end(), 1e-5F);
    }

    @Test
    void textWidthBorrowReturnsNullOnReentrantCallOrNullProvider() {
        assertNull(TextWidthOptimizer.borrow(null));
        assertNull(TextWidthOptimizer.borrowTail(null));
        assertNull(TextWidthOptimizer.borrowStyle(null));

        StringSplitter.WidthProvider provider = (cp, style) -> 5.0F;
        TextWidthOptimizer.WidthSink sink = TextWidthOptimizer.borrow(provider);
        assertNotNull(sink);
        sink.begin(provider);
        try {
            assertNull(TextWidthOptimizer.borrow(provider));
        } finally {
            sink.end();
        }
    }

    @Test
    void textWidthResetIfInUseClearsReentrantGuard() {
        StringSplitter.WidthProvider provider = (cp, style) -> 3.0F;
        TextWidthOptimizer.WidthSink sink = TextWidthOptimizer.borrow(provider);
        assertNotNull(sink);
        sink.begin(provider);
        sink.accept(0, Style.EMPTY, 'x');

        assertNull(TextWidthOptimizer.borrow(provider));
        sink.resetIfInUse();

        TextWidthOptimizer.WidthSink reborrowed = TextWidthOptimizer.borrow(provider);
        assertSame(sink, reborrowed);
        reborrowed.begin(provider);
        assertEquals(0.0F, reborrowed.end(), 1e-5F);
    }

    @Test
    void textWidthTailSinkAndStyleSinkTrackBoundsAndResetIfInUse() {
        StringSplitter.WidthProvider provider = (cp, style) -> 4.0F;

        TextWidthOptimizer.TailSink tailSink = TextWidthOptimizer.borrowTail(provider);
        assertNotNull(tailSink);
        tailSink.begin(provider, 8, 5);
        assertTrue(tailSink.accept(0, Style.EMPTY, 'a'));
        assertTrue(tailSink.accept(1, Style.EMPTY, 'b'));
        assertFalse(tailSink.accept(2, Style.EMPTY, 'c'));
        assertEquals(1, tailSink.end());

        tailSink.begin(provider, 4, 2);
        assertNull(TextWidthOptimizer.borrowTail(provider));
        tailSink.resetIfInUse();
        assertNotNull(TextWidthOptimizer.borrowTail(provider));

        Style italic = Style.EMPTY.withItalic(true);
        TextWidthOptimizer.StyleAtWidthSink styleSink = TextWidthOptimizer.borrowStyle(provider);
        assertNotNull(styleSink);
        styleSink.begin(provider, 5);
        assertTrue(styleSink.accept(0, Style.EMPTY, 'a'));
        assertFalse(styleSink.accept(1, italic, 'b'));
        assertEquals(italic, styleSink.end());

        styleSink.begin(provider, 5);
        assertNull(TextWidthOptimizer.borrowStyle(provider));
        styleSink.resetIfInUse();
        assertNotNull(TextWidthOptimizer.borrowStyle(provider));
    }

    // --- EntityNameTagOptimizer, EntityDistanceOptimizer, EntityShadowOptimizer ---

    @Test
    void entityNameTagOptimizerHandlesExactSplitAndMismatchComponents() {
        EntityNameTagOptimizer.setEnabled(true);
        assertTrue(EntityNameTagOptimizer.isEnabled());
        assertTrue(EntityNameTagOptimizer.isDeadmau5(Component.literal("deadmau5")));
        assertTrue(EntityNameTagOptimizer.isDeadmau5(
                Component.literal("dead").append("mau").append("5")));
        assertFalse(EntityNameTagOptimizer.isDeadmau5(Component.literal("deadmau50")));
        assertFalse(EntityNameTagOptimizer.isDeadmau5(Component.literal("Steve")));
        assertFalse(EntityNameTagOptimizer.isDeadmau5(null));
    }

    @Test
    void entityDistanceOptimizerClampsAndResets() {
        EntityDistanceOptimizer.setDistanceScale(0.10);
        assertEquals(0.25, EntityDistanceOptimizer.distanceScale(), 1e-9);
        EntityDistanceOptimizer.setDistanceScale(1.50);
        assertEquals(1.0, EntityDistanceOptimizer.distanceScale(), 1e-9);
        EntityDistanceOptimizer.setDistanceScale(0.75);
        assertEquals(0.75, EntityDistanceOptimizer.distanceScale(), 1e-9);
        EntityDistanceOptimizer.setDistanceScale(Double.NaN);
        assertEquals(1.0, EntityDistanceOptimizer.distanceScale(), 1e-9);
    }

    @Test
    void entityShadowOptimizerTogglesAndResets() {
        assertFalse(EntityShadowOptimizer.isTemporarilyDisabled());
        EntityShadowOptimizer.setTemporarilyDisabled(true);
        assertTrue(EntityShadowOptimizer.isTemporarilyDisabled());
        EntityShadowOptimizer.reset();
        assertFalse(EntityShadowOptimizer.isTemporarilyDisabled());
    }

    // --- TextureAnimationThrottler & AmbientTickBudget ---

    @Test
    void textureAnimationThrottlerClampsIntervalAndResets() {
        TextureAnimationThrottler.setInterval(0);
        assertEquals(1, TextureAnimationThrottler.getInterval());

        TextureAnimationThrottler.setInterval(-5);
        assertEquals(1, TextureAnimationThrottler.getInterval());

        TextureAnimationThrottler.setInterval(12);
        assertEquals(8, TextureAnimationThrottler.getInterval());

        TextureAnimationThrottler.reset();
        assertEquals(1, TextureAnimationThrottler.getInterval());
    }

    @Test
    void textureAnimationThrottlerRunsPerAtlasAtExpectedCadence() {
        TextureAnimationThrottler.setInterval(1);
        for (int i = 0; i < 10; i++) {
            assertTrue(TextureAnimationThrottler.shouldRunTick(i));
        }

        TextureAnimationThrottler.reset();
        TextureAnimationThrottler.setInterval(4);
        int ran = 0;
        int skipped = 0;
        for (int i = 0; i < 16; i++) {
            if (TextureAnimationThrottler.shouldRunTick(i)) {
                ran++;
            } else {
                skipped++;
            }
        }
        assertEquals(4, ran);
        assertEquals(12, skipped);
    }

    @Test
    void ambientTickBudgetClampsScaleAndHandlesNan() {
        AmbientTickBudget.setScale(0.10);
        assertEquals(0.25, AmbientTickBudget.getScale(), 1e-9);

        AmbientTickBudget.setScale(1.80);
        assertEquals(1.0, AmbientTickBudget.getScale(), 1e-9);

        AmbientTickBudget.setScale(0.5);
        AmbientTickBudget.setScale(Double.NaN);
        assertEquals(1.0, AmbientTickBudget.getScale(), 1e-9);
    }

    @Test
    void ambientTickBudgetScalesVanilla667IterationsAndGuaranteesMinimumOne() {
        AmbientTickBudget.reset();
        AmbientTickBudget.resetAttempts();
        assertEquals(667, AmbientTickBudget.effectiveIterations(667));
        assertEquals(1L, AmbientTickBudget.attempts());

        AmbientTickBudget.setScale(0.5);
        assertEquals(334, AmbientTickBudget.effectiveIterations(667));
        assertEquals(2L, AmbientTickBudget.attempts());

        AmbientTickBudget.setScale(0.25);
        assertEquals(167, AmbientTickBudget.effectiveIterations(667));
        assertEquals(1, AmbientTickBudget.effectiveIterations(1));
        assertEquals(4L, AmbientTickBudget.attempts());

        assertTrue(AmbientTickBudget.isAllowlistedEffect("minecraft:ash"));
        assertTrue(AmbientTickBudget.isAllowlistedEffect("cherry_leaves"));
        assertFalse(AmbientTickBudget.isAllowlistedEffect("minecraft:explosion"));
    }

    // --- FontWidthCache ---

    @Test
    void fontWidthCacheStoresAndRetrievesFormattedStrings() {
        FontWidthCache cache = new FontWidthCache();
        FontWidthCache.setEnabled(true);

        String formatted = "\u00A7a\u00A7lCompilium\u00A7r FPS: 120";
        assertEquals(-1, cache.get(formatted));
        assertFalse(cache.consumeHitFlag());

        cache.put(formatted, 88);
        assertEquals(88, cache.get(formatted));
        assertTrue(cache.consumeHitFlag());
        assertFalse(cache.consumeHitFlag());
        assertEquals(1, cache.hits());
        assertEquals(1, cache.misses());
    }

    @Test
    void fontWidthCacheHandlesUnicodeAndBidiStrings() {
        FontWidthCache cache = new FontWidthCache();
        FontWidthCache.setEnabled(true);

        String bidi = "\u200F\u0645\u0631\u062D\u0628\u0627";
        String cjk = "\u4E2D\u6587\u6D4B\u8BD5";
        String emoji = "\uD83D\uDE80\u2728";

        cache.put(bidi, 42);
        cache.put(cjk, 36);
        cache.put(emoji, 24);

        assertEquals(42, cache.get(bidi));
        assertEquals(36, cache.get(cjk));
        assertEquals(24, cache.get(emoji));
    }

    @Test
    void fontWidthCacheEnforcesMaxLengthBoundAndRejectsNegativeWidth() {
        FontWidthCache cache = new FontWidthCache();
        FontWidthCache.setEnabled(true);

        String exactMax = "x".repeat(FontWidthCache.MAX_LENGTH);
        String overMax = "x".repeat(FontWidthCache.MAX_LENGTH + 1);

        cache.put(exactMax, 512);
        cache.put(overMax, 516);
        cache.put("neg", -1);

        assertEquals(512, cache.get(exactMax));
        assertEquals(-1, cache.get(overMax));
        assertEquals(-1, cache.get("neg"));
    }

    @Test
    void fontWidthCacheIsolatesOwnerThreadFromWorkerThread() throws Exception {
        FontWidthCache cache = new FontWidthCache();
        FontWidthCache.setEnabled(true);

        cache.put("render_key", 77);
        assertEquals(77, cache.get("render_key"));

        AtomicInteger workerGet = new AtomicInteger();
        AtomicBoolean workerHitFlag = new AtomicBoolean(true);
        Thread worker = new Thread(() -> {
            cache.put("render_key", 999);
            cache.put("worker_key", 111);
            workerGet.set(cache.get("render_key"));
            workerHitFlag.set(cache.consumeHitFlag());
        });
        worker.start();
        worker.join(3000);

        assertEquals(-1, workerGet.get());
        assertFalse(workerHitFlag.get());
        assertEquals(77, cache.get("render_key"));
        assertEquals(-1, cache.get("worker_key"));
    }

    @Test
    void fontWidthCacheCrossThreadInvalidateFlushesOnNextOwnerAccess() throws Exception {
        FontWidthCache cache = new FontWidthCache();
        FontWidthCache.setEnabled(true);

        cache.put("hello", 30);
        assertEquals(30, cache.get("hello"));

        Thread reloader = new Thread(cache::invalidate);
        reloader.start();
        reloader.join(3000);

        assertEquals(-1, cache.get("hello"));
        cache.put("hello", 45);
        assertEquals(45, cache.get("hello"));
        assertTrue(cache.consumeHitFlag());

        Thread secondReload = new Thread(cache::invalidate);
        secondReload.start();
        secondReload.join(3000);
        assertFalse(secondReload.isAlive());
        cache.put("new", 42);
        assertEquals(-1, cache.get("hello"));
        assertEquals(42, cache.get("new"));
    }

    // --- BoundedTaskScheduler ---

    @Test
    void boundedTaskSchedulerExecutesHighBeforeLowPriority() throws Exception {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        CountDownLatch allDone = new CountDownLatch(3);

        try (BoundedTaskScheduler scheduler = new BoundedTaskScheduler(16, err -> fail(err))) {
            scheduler.submit(BoundedTaskScheduler.Priority.HIGH, "blocker", () -> {
                workerStarted.countDown();
                try {
                    assertTrue(releaseWorker.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

            scheduler.submit(BoundedTaskScheduler.Priority.LOW, "low-1", () -> {
                order.add("LOW");
                allDone.countDown();
            });
            scheduler.submit(BoundedTaskScheduler.Priority.NORMAL, "norm-1", () -> {
                order.add("NORMAL");
                allDone.countDown();
            });
            scheduler.submit(BoundedTaskScheduler.Priority.HIGH, "high-1", () -> {
                order.add("HIGH");
                allDone.countDown();
            });

            releaseWorker.countDown();
            assertTrue(allDone.await(5, TimeUnit.SECONDS));
            assertEquals(List.of("HIGH", "NORMAL", "LOW"), order);
            scheduler.closeAsync().get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void boundedTaskSchedulerCoalescesDuplicateKeysAndSupersedesPreviousHandle() throws Exception {
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        CountDownLatch ranReplacement = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();

        try (BoundedTaskScheduler scheduler = new BoundedTaskScheduler(16, err -> fail(err))) {
            scheduler.submit(BoundedTaskScheduler.Priority.HIGH, "blocker", () -> {
                workerStarted.countDown();
                try {
                    assertTrue(releaseWorker.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

            BoundedTaskScheduler.TaskHandle first = scheduler.submit(
                    BoundedTaskScheduler.Priority.LOW, "same-key", () -> runs.addAndGet(1));
            BoundedTaskScheduler.TaskHandle second = scheduler.submit(
                    BoundedTaskScheduler.Priority.HIGH, "same-key", () -> {
                        runs.addAndGet(10);
                        ranReplacement.countDown();
                    });

            assertTrue(first.isCancelled());
            assertTrue(first.isDone());
            assertTrue(second.isAccepted());
            assertEquals(1, scheduler.coalescedCount());

            releaseWorker.countDown();
            assertTrue(ranReplacement.await(5, TimeUnit.SECONDS));
            scheduler.closeAsync().get(5, TimeUnit.SECONDS);
            assertEquals(10, runs.get());
        }
    }

    @Test
    void boundedTaskSchedulerEnforcesQueueBoundAndEvictsLowerPriority() throws Exception {
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        List<String> executed = Collections.synchronizedList(new ArrayList<>());

        try (BoundedTaskScheduler scheduler = new BoundedTaskScheduler(2, err -> fail(err))) {
            scheduler.submit(BoundedTaskScheduler.Priority.HIGH, "blocker", () -> {
                workerStarted.countDown();
                try {
                    assertTrue(releaseWorker.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

            BoundedTaskScheduler.TaskHandle low1 = scheduler.submit(
                    BoundedTaskScheduler.Priority.LOW, "l1", () -> executed.add("l1"));
            BoundedTaskScheduler.TaskHandle low2 = scheduler.submit(
                    BoundedTaskScheduler.Priority.LOW, "l2", () -> executed.add("l2"));
            assertTrue(low1.isAccepted());
            assertTrue(low2.isAccepted());

            // Queue is full (size 2). Submitting HIGH evicts oldest LOW (l1).
            BoundedTaskScheduler.TaskHandle high = scheduler.submit(
                    BoundedTaskScheduler.Priority.HIGH, "h1", () -> executed.add("h1"));
            assertTrue(high.isAccepted());
            assertTrue(low1.isCancelled());

            BoundedTaskScheduler.TaskHandle high2 = scheduler.submit(
                    BoundedTaskScheduler.Priority.HIGH, "h2", () -> executed.add("h2"));
            assertTrue(high2.isAccepted());
            BoundedTaskScheduler.TaskHandle rejectedLow = scheduler.submit(
                    BoundedTaskScheduler.Priority.LOW, "l3", () -> executed.add("l3"));
            assertFalse(rejectedLow.isAccepted());
            assertTrue(rejectedLow.isCancelled());

            releaseWorker.countDown();
            scheduler.closeAsync().get(5, TimeUnit.SECONDS);
            assertTrue(executed.contains("h1"));
            assertTrue(executed.contains("h2"));
            assertFalse(executed.contains("l1"));
            assertFalse(executed.contains("l3"));
        }
    }

    @Test
    void boundedTaskSchedulerCancelsPendingTaskViaHandle() throws Exception {
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        AtomicBoolean ran = new AtomicBoolean();

        try (BoundedTaskScheduler scheduler = new BoundedTaskScheduler(8, err -> fail(err))) {
            scheduler.submit(BoundedTaskScheduler.Priority.HIGH, "blocker", () -> {
                workerStarted.countDown();
                try {
                    assertTrue(releaseWorker.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

            BoundedTaskScheduler.TaskHandle handle = scheduler.submit(
                    BoundedTaskScheduler.Priority.NORMAL, "cancel-me", () -> ran.set(true));
            assertTrue(handle.cancel());
            assertTrue(handle.isCancelled());
            assertTrue(handle.isDone());
            assertFalse(handle.cancel());
            assertEquals(1, scheduler.cancelledCount());

            releaseWorker.countDown();
            scheduler.closeAsync().get(5, TimeUnit.SECONDS);
            assertFalse(ran.get());
        }
    }

    @Test
    void boundedTaskSchedulerBoostsAgedLowTaskAboveNewNormalTask() throws Exception {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        CountDownLatch agedSubmitted = new CountDownLatch(1);

        try (BoundedTaskScheduler scheduler = new BoundedTaskScheduler(8, err -> fail(err))) {
            scheduler.submit(BoundedTaskScheduler.Priority.HIGH, "blocker", () -> {
                workerStarted.countDown();
                try {
                    assertTrue(releaseWorker.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

            // Submit LOW task first and let it age past the 5s LOW->NORMAL boost threshold.
            scheduler.submit(BoundedTaskScheduler.Priority.LOW, "aged-low", () -> order.add("AGED_LOW"));
            agedSubmitted.countDown();
            Thread.sleep(5_150L);

            // Submit a fresh NORMAL task with higher seq; aged LOW should run first because both are NORMAL rank and aged LOW has lower seq.
            scheduler.submit(BoundedTaskScheduler.Priority.NORMAL, "fresh-normal", () -> order.add("FRESH_NORMAL"));

            releaseWorker.countDown();
            scheduler.closeAsync().get(5, TimeUnit.SECONDS);
            assertEquals(List.of("AGED_LOW", "FRESH_NORMAL"), order);
        }
    }

    @Test
    void boundedTaskSchedulerRejectsAfterCloseAsyncAndDrainsPending() throws Exception {
        AtomicInteger executed = new AtomicInteger();
        AtomicReference<Throwable> error = new AtomicReference<>();
        BoundedTaskScheduler scheduler = new BoundedTaskScheduler(8, error::set);

        scheduler.submit(BoundedTaskScheduler.Priority.NORMAL, "t1", executed::incrementAndGet);
        scheduler.submit(BoundedTaskScheduler.Priority.NORMAL, "t2", () -> {
            throw new IllegalStateException("boom");
        });
        var closed = scheduler.closeAsync();
        BoundedTaskScheduler.TaskHandle rejected = scheduler.submit(
                BoundedTaskScheduler.Priority.HIGH, "after-close", executed::incrementAndGet);

        assertFalse(rejected.isAccepted());
        closed.get(5, TimeUnit.SECONDS);

        assertEquals(1, executed.get());
        assertEquals(1, scheduler.failedCount());
        assertNotNull(error.get());
        assertEquals(0, scheduler.pendingCount());
    }
}
