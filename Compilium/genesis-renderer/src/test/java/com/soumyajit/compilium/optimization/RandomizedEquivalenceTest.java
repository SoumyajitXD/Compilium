package com.soumyajit.compilium.optimization;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.Tesselator;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

final class RandomizedEquivalenceTest {

    private static final ParticleRenderType MODDED_RENDER_TYPE = new ParticleRenderType() {
        @Override
        public void begin(BufferBuilder builder, TextureManager textureManager) {
        }

        @Override
        public void end(Tesselator tesselator) {
        }

        @Override
        public String toString() {
            return "MODDED_CUSTOM";
        }
    };

    @AfterEach
    void resetStaticState() {
        EntityCullingOptimizer.setEnabled(false);
        EntityCullingOptimizer.resetCounters();
        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(false);
        ParticleRenderOptimizer.resetCounters();
        ParticleProviderOptimizer.setEnabled(false);
        EntityNameTagOptimizer.setEnabled(false);
        TextureAnimationThrottler.reset();
    }

    // --- EntityCullingOptimizer randomized equivalence ---

    @Test
    void entityCullingNeedsFallbackBoxMatchesVanillaInflateAcross1200RandomBoxes() {
        Random rng = new Random(133742L);
        double[] specials = {
                0.0, -0.0, 0.5, -0.5, 1.0, -1.0,
                1e-308, -1e-308, 1e150, -1e150, 1e308, -1e308,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN
        };

        for (int i = 0; i < 1200; i++) {
            double x1 = i < 200 ? specials[rng.nextInt(specials.length)] : (rng.nextDouble() - 0.5) * 2000.0;
            double y1 = i < 200 ? specials[rng.nextInt(specials.length)] : (rng.nextDouble() - 0.5) * 512.0;
            double z1 = i < 200 ? specials[rng.nextInt(specials.length)] : (rng.nextDouble() - 0.5) * 2000.0;
            double x2 = i < 200 ? specials[rng.nextInt(specials.length)] : (rng.nextBoolean() ? x1 : x1 + rng.nextDouble() * 20.0);
            double y2 = i < 200 ? specials[rng.nextInt(specials.length)] : (rng.nextBoolean() ? y1 : y1 + rng.nextDouble() * 20.0);
            double z2 = i < 200 ? specials[rng.nextInt(specials.length)] : (rng.nextBoolean() ? z1 : z1 + rng.nextDouble() * 20.0);

            AABB raw = new AABB(x1, y1, z1, x2, y2, z2);
            AABB inflated = raw.inflate(0.5D);
            boolean expected = inflated.hasNaN() || inflated.getSize() == 0.0D;
            boolean actual = EntityCullingOptimizer.needsFallbackBox(
                    raw.minX - 0.5D, raw.minY - 0.5D, raw.minZ - 0.5D,
                    raw.maxX + 0.5D, raw.maxY + 0.5D, raw.maxZ + 0.5D
            );
            assertEquals(expected, actual, "Mismatch at case " + i + " raw=" + raw);
        }
    }

    @Test
    void entityCullingNeedsFallbackBoxHandlesEachNanCoordinate() {
        assertTrue(EntityCullingOptimizer.needsFallbackBox(Double.NaN, 0, 0, 1, 1, 1));
        assertTrue(EntityCullingOptimizer.needsFallbackBox(0, Double.NaN, 0, 1, 1, 1));
        assertTrue(EntityCullingOptimizer.needsFallbackBox(0, 0, Double.NaN, 1, 1, 1));
        assertTrue(EntityCullingOptimizer.needsFallbackBox(0, 0, 0, Double.NaN, 1, 1));
        assertTrue(EntityCullingOptimizer.needsFallbackBox(0, 0, 0, 1, Double.NaN, 1));
        assertTrue(EntityCullingOptimizer.needsFallbackBox(0, 0, 0, 1, 1, Double.NaN));
    }

    @Test
    void entityCullingNeedsFallbackBoxHandlesZeroSizeAndInvertedAndInfiniteBoxes() {
        // Zero-size box
        assertTrue(EntityCullingOptimizer.needsFallbackBox(5.0, 5.0, 5.0, 5.0, 5.0, 5.0));
        // Inverted box where sum of deltas happens to be zero
        assertTrue(EntityCullingOptimizer.needsFallbackBox(1.0, 0.0, 0.0, 0.0, 1.0, 0.0));
        // +Inf/-Inf producing NaN size (matches AABB.getSize() == 0.0 being false)
        assertFalse(EntityCullingOptimizer.needsFallbackBox(
                Double.POSITIVE_INFINITY, 0.0, 0.0,
                Double.POSITIVE_INFINITY, 1.0, 1.0
        ));
        // Huge finite box
        assertFalse(EntityCullingOptimizer.needsFallbackBox(-1e300, -1e300, -1e300, 1e300, 1e300, 1e300));
    }

    @Test
    void entityCullingTracksCountersAndEnabledFlag() {
        assertFalse(EntityCullingOptimizer.isEnabled());
        EntityCullingOptimizer.setEnabled(true);
        assertTrue(EntityCullingOptimizer.isEnabled());

        EntityCullingOptimizer.recordAvoidedAllocation();
        EntityCullingOptimizer.recordAvoidedAllocation();
        assertEquals(2L, EntityCullingOptimizer.avoidedAllocations());

        EntityCullingOptimizer.resetCounters();
        assertEquals(0L, EntityCullingOptimizer.avoidedAllocations());
    }

    // --- ParticleRenderOptimizer strict allowlist ---

    @Test
    void particleRenderAllowlistMatchesExactVanillaTypes() {
        assertTrue(ParticleRenderOptimizer.isSafeVanillaRenderType(ParticleRenderType.TERRAIN_SHEET));
        assertTrue(ParticleRenderOptimizer.isSafeVanillaRenderType(ParticleRenderType.PARTICLE_SHEET_OPAQUE));
        assertTrue(ParticleRenderOptimizer.isSafeVanillaRenderType(ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT));
        assertTrue(ParticleRenderOptimizer.isSafeVanillaRenderType(ParticleRenderType.PARTICLE_SHEET_LIT));

        assertFalse(ParticleRenderOptimizer.isSafeVanillaRenderType(ParticleRenderType.CUSTOM));
        assertFalse(ParticleRenderOptimizer.isSafeVanillaRenderType(MODDED_RENDER_TYPE));
        assertFalse(ParticleRenderOptimizer.isSafeVanillaRenderType(null));
    }

    @Test
    void particleRenderNeverSkipsCustomOrModdedOrNonCollectionIterables() {
        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(true);
        Iterable<Object> emptyNonCollection = () -> List.of().iterator();

        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(ParticleRenderType.CUSTOM, List.of()));
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(ParticleRenderType.CUSTOM, null));
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(MODDED_RENDER_TYPE, List.of()));
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(MODDED_RENDER_TYPE, null));
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(ParticleRenderType.TERRAIN_SHEET, emptyNonCollection));
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(ParticleRenderType.PARTICLE_SHEET_OPAQUE, List.of("p")));
    }

    @Test
    void particleRenderRandomizedAllowlistFuzz500Cases() {
        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(true);
        ParticleRenderType[] types = {
                ParticleRenderType.TERRAIN_SHEET,
                ParticleRenderType.PARTICLE_SHEET_OPAQUE,
                ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT,
                ParticleRenderType.PARTICLE_SHEET_LIT,
                ParticleRenderType.CUSTOM,
                MODDED_RENDER_TYPE
        };
        Random rng = new Random(991122L);

        for (int i = 0; i < 500; i++) {
            ParticleRenderType type = types[rng.nextInt(types.length)];
            int bucketKind = rng.nextInt(5);
            Iterable<String> bucket;
            boolean isEmptyCollectionOrNull;
            switch (bucketKind) {
                case 0 -> {
                    bucket = new ArrayList<>();
                    isEmptyCollectionOrNull = true;
                }
                case 1 -> {
                    bucket = new HashSet<>();
                    isEmptyCollectionOrNull = true;
                }
                case 2 -> {
                    bucket = new ArrayDeque<>(List.of("particle"));
                    isEmptyCollectionOrNull = false;
                }
                case 3 -> {
                    bucket = null;
                    isEmptyCollectionOrNull = true;
                }
                default -> {
                    bucket = () -> List.<String>of().iterator();
                    isEmptyCollectionOrNull = false;
                }
            }

            boolean allowlisted = type != ParticleRenderType.CUSTOM && type != MODDED_RENDER_TYPE;
            boolean expected = allowlisted && isEmptyCollectionOrNull;
            assertEquals(expected, ParticleRenderOptimizer.shouldSkipBucket(type, bucket), "Case " + i);
        }
    }

    @Test
    void particleRenderDoesNotSkipWhenDisabled() {
        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(false);
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(ParticleRenderType.TERRAIN_SHEET, List.of()));
        assertFalse(ParticleRenderOptimizer.shouldSkipBucket(ParticleRenderType.PARTICLE_SHEET_LIT, null));
        assertEquals(0L, ParticleRenderOptimizer.bucketsEvaluated());
        assertEquals(0L, ParticleRenderOptimizer.emptyBucketsSkipped());
    }

    // --- ParticleProviderOptimizer randomized equivalence ---

    @Test
    void particleProviderFastLookupMatchesReferenceIdentityMapAcross500Steps() {
        ParticleProviderOptimizer<Object, String> optimizer = new ParticleProviderOptimizer<>();
        ParticleProviderOptimizer.setEnabled(true);

        Object[] keys = {new Object(), new Object(), new Object(), new Object(), new Object(), new Object()};
        Map<Object, Object> reference = new IdentityHashMap<>();
        Random rng = new Random(445566L);

        for (int i = 0; i < 500; i++) {
            if (i % 80 == 0) {
                optimizer.invalidate();
                reference.clear();
            }
            Object key = keys[rng.nextInt(keys.length)];
            Object expected = reference.get(key);
            Object actual = optimizer.getFast(key);
            assertSame(expected, actual, "Step " + i);

            if (actual == null) {
                String resolved = rng.nextInt(5) == 0 ? null : "Provider_" + i;
                optimizer.putFast(key, resolved);
                reference.put(key, resolved == null ? ParticleProviderOptimizer.MISSING : resolved);
            }
        }
    }

    // --- EntityNameTagOptimizer randomized equivalence ---

    @Test
    void entityNameTagIsDeadmau5MatchesGetStringAcross400RandomComponents() {
        Random rng = new Random(887766L);
        String[] segments = {"dead", "mau", "5", "", "Dead", "mau5", "player", "deadmau5", " "};

        for (int i = 0; i < 400; i++) {
            MutableComponent comp = Component.empty();
            if (i % 10 == 0) {
                // Force exact split variants frequently
                int split = rng.nextInt(9);
                comp.append(Component.literal("deadmau5".substring(0, split)));
                comp.append(Component.literal("deadmau5".substring(split)));
            } else {
                int parts = 1 + rng.nextInt(4);
                for (int p = 0; p < parts; p++) {
                    comp.append(Component.literal(segments[rng.nextInt(segments.length)]));
                }
            }
            boolean expected = "deadmau5".equals(comp.getString());
            boolean actual = EntityNameTagOptimizer.isDeadmau5(comp);
            assertEquals(expected, actual, "Mismatch for '" + comp.getString() + "' at case " + i);
        }
    }

    // --- TextureAnimationThrottler randomized equivalence ---

    @Test
    void textureAnimationThrottlerShouldRunTickMatchesFloorModAcrossIntervals() {
        for (int interval = 1; interval <= 8; interval++) {
            TextureAnimationThrottler.setInterval(interval);
            for (int tick = -32; tick <= 64; tick++) {
                boolean expected = interval <= 1 || Math.floorMod(tick, interval) == 0;
                assertEquals(expected, TextureAnimationThrottler.shouldRunTick(tick),
                        "interval=" + interval + " tick=" + tick);
            }
        }
    }
}
