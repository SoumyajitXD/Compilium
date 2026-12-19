package com.soumyajit.compilium.diagnostics;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded, opt-in diagnostic counters for correlating long frames with internal
 * renderer activity (chunk mesh builds, render-thread uploads, particle buckets skipped,
 * entity cull checks, font width cache hits/misses).
 * <p>
 * When disabled, all record methods return immediately after a single volatile read.
 */
public final class RenderHotspotCounters {
    private static volatile boolean enabled;

    private static final AtomicLong CHUNK_MESH_BUILDS = new AtomicLong();
    private static final AtomicLong CHUNK_UPLOADS = new AtomicLong();
    private static final AtomicLong PARTICLE_BUCKETS_SKIPPED = new AtomicLong();
    private static final AtomicLong ENTITY_CULL_CHECKS = new AtomicLong();
    private static final AtomicLong FONT_CACHE_HITS = new AtomicLong();
    private static final AtomicLong FONT_CACHE_MISSES = new AtomicLong();
    private static final AtomicLong LONG_FRAMES_OVER_33MS = new AtomicLong();

    public record Snapshot(
            boolean enabled,
            long chunkMeshBuilds,
            long chunkUploads,
            long particleBucketsSkipped,
            long entityCullChecks,
            long fontCacheHits,
            long fontCacheMisses,
            long longFramesOver33Ms
    ) { }

    private RenderHotspotCounters() { }

    public static void setEnabled(boolean enable) {
        enabled = enable;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void recordChunkMeshBuild() { if (enabled) CHUNK_MESH_BUILDS.incrementAndGet(); }
    public static void recordChunkUpload() { if (enabled) CHUNK_UPLOADS.incrementAndGet(); }
    public static void recordParticleBucketSkipped() { if (enabled) PARTICLE_BUCKETS_SKIPPED.incrementAndGet(); }
    public static void recordEntityCullCheck() { if (enabled) ENTITY_CULL_CHECKS.incrementAndGet(); }
    public static void recordFontCacheHit() { if (enabled) FONT_CACHE_HITS.incrementAndGet(); }
    public static void recordFontCacheMiss() { if (enabled) FONT_CACHE_MISSES.incrementAndGet(); }
    public static void recordLongFrame() { if (enabled) LONG_FRAMES_OVER_33MS.incrementAndGet(); }

    public static Snapshot snapshot() {
        return new Snapshot(
                enabled,
                CHUNK_MESH_BUILDS.get(),
                CHUNK_UPLOADS.get(),
                PARTICLE_BUCKETS_SKIPPED.get(),
                ENTITY_CULL_CHECKS.get(),
                FONT_CACHE_HITS.get(),
                FONT_CACHE_MISSES.get(),
                LONG_FRAMES_OVER_33MS.get()
        );
    }

    public static void reset() {
        CHUNK_MESH_BUILDS.set(0L);
        CHUNK_UPLOADS.set(0L);
        PARTICLE_BUCKETS_SKIPPED.set(0L);
        ENTITY_CULL_CHECKS.set(0L);
        FONT_CACHE_HITS.set(0L);
        FONT_CACHE_MISSES.set(0L);
        LONG_FRAMES_OVER_33MS.set(0L);
    }
}
