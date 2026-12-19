package com.soumyajit.compilium.optimization;

import com.soumyajit.compilium.diagnostics.RenderHotspotCounters;
import net.minecraft.client.particle.ParticleRenderType;

import java.util.Collection;

/**
 * Skips empty particle render-type buckets before shader/texture setup and BufferBuilder begin/end.
 * Quality-preserving: an empty bucket produces zero vertices and zero visible output.
 */
public final class ParticleRenderOptimizer {
    private static volatile boolean skipEmptyBucketsEnabled;
    private static long bucketsEvaluated;
    private static long emptyBucketsSkipped;

    private ParticleRenderOptimizer() { }

    public static void setSkipEmptyBucketsEnabled(boolean enabled) {
        skipEmptyBucketsEnabled = enabled;
    }

    public static boolean isSkipEmptyBucketsEnabled() {
        return skipEmptyBucketsEnabled;
    }

    /**
     * Returns true only for verified vanilla particle render types whose begin/end setup has no side effects
     * when zero vertices are emitted. Modded and CUSTOM render types are never skipped.
     */
    public static boolean isSafeVanillaRenderType(Object renderType) {
        return renderType == ParticleRenderType.TERRAIN_SHEET
                || renderType == ParticleRenderType.PARTICLE_SHEET_OPAQUE
                || renderType == ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT
                || renderType == ParticleRenderType.PARTICLE_SHEET_LIT;
    }

    /**
     * Returns true when the bucket belongs to a safe vanilla render type and is provably empty.
     */
    public static boolean shouldSkipBucket(Object renderType, Iterable<?> bucket) {
        if (!skipEmptyBucketsEnabled || !isSafeVanillaRenderType(renderType)) {
            return false;
        }
        return shouldSkipBucket(bucket);
    }

    /**
     * Returns true when the bucket is provably empty and can skip render-type begin/end setup.
     * Non-Collection Iterables are never skipped to preserve arbitrary modded container semantics.
     */
    public static boolean shouldSkipBucket(Iterable<?> bucket) {
        if (!skipEmptyBucketsEnabled) {
            return false;
        }
        bucketsEvaluated++;
        if (bucket == null) {
            emptyBucketsSkipped++;
            RenderHotspotCounters.recordParticleBucketSkipped();
            return true;
        }
        if (bucket instanceof Collection<?> collection && collection.isEmpty()) {
            emptyBucketsSkipped++;
            RenderHotspotCounters.recordParticleBucketSkipped();
            return true;
        }
        return false;
    }

    public static long bucketsEvaluated() { return bucketsEvaluated; }
    public static long emptyBucketsSkipped() { return emptyBucketsSkipped; }
    public static void resetCounters() { bucketsEvaluated = 0; emptyBucketsSkipped = 0; }
}
