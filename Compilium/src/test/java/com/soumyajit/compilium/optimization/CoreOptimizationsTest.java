package com.soumyajit.compilium.optimization;

import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

final class CoreOptimizationsTest {
    @AfterEach
    void cleanup() {
        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(false);
        ParticleRenderOptimizer.resetCounters();
        ParticleProviderOptimizer.setEnabled(false);
        EntityCullingOptimizer.setEnabled(false);
        EntityCullingOptimizer.resetCounters();
        FontWidthCache.setEnabled(false);
        TextWidthOptimizer.setEnabled(false);
        TextWidthOptimizer.setExtendedEnabled(false);
        TextWidthOptimizer.resetCounters();
        EntityNameTagOptimizer.setEnabled(false);
        EntityDistanceOptimizer.resetDistanceScale();
        EntityShadowOptimizer.reset();
        TextureAnimationThrottler.reset();
    }

    @Test
    void emptyParticleBucketSkippedOnlyWhenEmptyCollectionAndEnabled() {
        List<String> empty = List.of();
        List<String> nonEmpty = List.of("p1");
        Iterable<String> customIterable = () -> List.<String>of().iterator();

        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(empty));
        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(true);

        assertTrue(ParticleRenderOptimizer.shouldSkipBucket(empty));
        assertTrue(ParticleRenderOptimizer.shouldSkipBucket(null));
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(nonEmpty));
        // Non-Collection iterables must never be skipped.
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(customIterable));
        assertEquals(2, ParticleRenderOptimizer.emptyBucketsSkipped());
    }

    @Test
    void particleProviderGetFastAndPutFastHandleHitsMissesAndNullSentinel() {
        ParticleProviderOptimizer<String, String> optimizer = new ParticleProviderOptimizer<>();
        assertNull(optimizer.getFast("flame"));
        optimizer.putFast("flame", "IgnoredWhenDisabled");
        assertEquals(0, optimizer.size());

        ParticleProviderOptimizer.setEnabled(true);
        assertNull(optimizer.getFast("flame"));
        assertEquals(1, optimizer.misses());

        optimizer.putFast("flame", "FlameProvider");
        assertEquals("FlameProvider", optimizer.getFast("flame"));
        assertEquals("FlameProvider", optimizer.getFast("flame"));
        assertEquals(2, optimizer.hits());

        optimizer.putFast("missing", null);
        assertSame(ParticleProviderOptimizer.MISSING, optimizer.getFast("missing"));
        assertEquals(3, optimizer.hits());

        optimizer.invalidate();
        assertEquals(0, optimizer.size());
        assertNull(optimizer.getFast("flame"));
    }

    @Test
    void entityCullingOptimizerDetectsFallbackCases() {
        assertFalse(EntityCullingOptimizer.needsFallbackBox(-1, 0, -1, 1, 2, 1));
        assertTrue(EntityCullingOptimizer.needsFallbackBox(Double.NaN, 0, 0, 1, 1, 1));
        assertTrue(EntityCullingOptimizer.needsFallbackBox(1, 2, 3, 1, 2, 3));
    }

    @Test
    void fontWidthCacheBoundsLengthAndInvalidatesViaRegistry() {
        FontWidthCache cache = FontWidthCacheRegistry.register(new FontWidthCache());
        FontWidthCache.setEnabled(true);

        cache.put("FPS: 60", 42);
        assertEquals(42, cache.get("FPS: 60"));

        String tooLong = "x".repeat(FontWidthCache.MAX_LENGTH + 1);
        cache.put(tooLong, 500);
        assertEquals(-1, cache.get(tooLong));

        FontWidthCacheRegistry.invalidateAll();
        assertEquals(-1, cache.get("FPS: 60"));
    }

    @Test
    void textWidthTailSinkAndStyleAtWidthSinkMatchBehaviorAndReuse() {
        StringSplitter.WidthProvider provider = (cp, style) -> 5.0F;

        TextWidthOptimizer.TailSink tailSink = TextWidthOptimizer.borrowTail(provider);
        assertNotNull(tailSink);
        tailSink.begin(provider, 10, 4);
        assertNull(TextWidthOptimizer.borrowTail(provider));
        assertTrue(tailSink.accept(0, Style.EMPTY, 'a'));
        assertTrue(tailSink.accept(1, Style.EMPTY, 'b'));
        assertFalse(tailSink.accept(2, Style.EMPTY, 'c'));
        assertEquals(1, tailSink.end());
        assertSame(tailSink, TextWidthOptimizer.borrowTail(provider));

        Style bold = Style.EMPTY.withBold(true);
        TextWidthOptimizer.StyleAtWidthSink styleSink = TextWidthOptimizer.borrowStyle(provider);
        assertNotNull(styleSink);
        styleSink.begin(provider, 6);
        assertNull(TextWidthOptimizer.borrowStyle(provider));
        assertTrue(styleSink.accept(0, Style.EMPTY, 'a'));
        assertFalse(styleSink.accept(1, bold, 'b'));
        assertEquals(bold, styleSink.end());
        assertSame(styleSink, TextWidthOptimizer.borrowStyle(provider));
    }

    @Test
    void entityNameTagOptimizerDetectsDeadmau5WithoutFalsePositives() {
        assertTrue(EntityNameTagOptimizer.isDeadmau5(Component.literal("deadmau5")));
        assertTrue(EntityNameTagOptimizer.isDeadmau5(
                Component.literal("dead").append(Component.literal("mau5"))));
        assertFalse(EntityNameTagOptimizer.isDeadmau5(Component.literal("Deadmau5")));
        assertFalse(EntityNameTagOptimizer.isDeadmau5(Component.literal("deadmau")));
        assertFalse(EntityNameTagOptimizer.isDeadmau5(Component.literal("deadmau5!")));
        assertFalse(EntityNameTagOptimizer.isDeadmau5(null));
    }

    @Test
    void entityDistanceAndShadowOptimizersClampAndResetCleanly() {
        assertEquals(1.0D, EntityDistanceOptimizer.distanceScale(), 1e-9);
        EntityDistanceOptimizer.setDistanceScale(0.1D);
        assertEquals(0.25D, EntityDistanceOptimizer.distanceScale(), 1e-9);
        EntityDistanceOptimizer.setDistanceScale(1.8D);
        assertEquals(1.0D, EntityDistanceOptimizer.distanceScale(), 1e-9);
        EntityDistanceOptimizer.setDistanceScale(0.6D);
        assertEquals(0.6D, EntityDistanceOptimizer.distanceScale(), 1e-9);
        EntityDistanceOptimizer.setDistanceScale(Double.NaN);
        assertEquals(1.0D, EntityDistanceOptimizer.distanceScale(), 1e-9);

        assertFalse(EntityShadowOptimizer.isTemporarilyDisabled());
        EntityShadowOptimizer.setTemporarilyDisabled(true);
        assertTrue(EntityShadowOptimizer.isTemporarilyDisabled());
        EntityShadowOptimizer.reset();
        assertFalse(EntityShadowOptimizer.isTemporarilyDisabled());
    }

    @Test
    void textureAnimationThrottlerRunsPerAtlasTickCadence() {
        TextureAnimationThrottler.setInterval(3);
        assertTrue(TextureAnimationThrottler.shouldRunTick(0));
        assertFalse(TextureAnimationThrottler.shouldRunTick(1));
        assertFalse(TextureAnimationThrottler.shouldRunTick(2));
        assertTrue(TextureAnimationThrottler.shouldRunTick(3));
        assertTrue(TextureAnimationThrottler.shouldRunTick(-3));
    }

    @Test
    void particleProviderGetOrResolveComputesOnceOnHit() {
        ParticleProviderOptimizer<String, String> cache = new ParticleProviderOptimizer<>();
        ParticleProviderOptimizer.setEnabled(true);
        AtomicInteger calls = new AtomicInteger();
        String first = cache.getOrResolve("key1", k -> "val-" + calls.incrementAndGet());
        String second = cache.getOrResolve("key1", k -> "val-" + calls.incrementAndGet());
        assertEquals("val-1", first);
        assertEquals("val-1", second);
        assertEquals(1, calls.get());
        cache.invalidate();
        assertEquals("val-2", cache.getOrResolve("key1", k -> "val-" + calls.incrementAndGet()));
    }
}
