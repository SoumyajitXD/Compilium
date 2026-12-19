package com.soumyajit.compilium.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CompiliumConfigTest {
    @Test
    void specDefinesDefaultDisabledDiagnosticsAndExperimentalOptimizations() {
        assertTrue(CompiliumConfig.SPEC.isLoaded() || CompiliumConfig.DEVELOPMENT_DIAGNOSTICS != null);
        assertEquals(false, CompiliumConfig.DEVELOPMENT_DIAGNOSTICS.getDefault());
        assertEquals("BALANCED", CompiliumConfig.PERFORMANCE_PROFILE.getDefault());
        assertEquals(60, CompiliumConfig.TARGET_FPS.getDefault());
        assertEquals(false, CompiliumConfig.OVERLAY_ENABLED.getDefault());

        // Core Quality-Preserving Optimizations (safe defaults enabled in V1.1.0-dev.1)
        assertEquals(true, CompiliumConfig.SKIP_EMPTY_PARTICLE_BUCKETS.getDefault());
        assertEquals(true, CompiliumConfig.PARTICLE_PROVIDER_CACHE.getDefault());
        assertEquals(true, CompiliumConfig.ENTITY_CULLING_NO_ALLOC.getDefault());
        assertEquals(true, CompiliumConfig.BLOCK_ENTITY_DISTANCE_NO_ALLOC.getDefault());
        assertEquals(true, CompiliumConfig.FONT_WIDTH_CACHE.getDefault());
        assertEquals(true, CompiliumConfig.STRING_SPLITTER_WIDTH_NO_ALLOC.getDefault());
        assertEquals(true, CompiliumConfig.STRING_SPLITTER_EXTENDED_NO_ALLOC.getDefault());
        assertEquals(true, CompiliumConfig.ENTITY_NAME_TAG_NO_ALLOC.getDefault());

        // Adaptive Controller & Permissions
        assertEquals(false, CompiliumConfig.ADAPTIVE_ENABLED.getDefault());
        assertEquals(false, CompiliumConfig.PERSIST_LEARNING.getDefault());
        assertEquals(true, CompiliumConfig.ALLOW_EXPLORATION.getDefault());
        assertEquals(-1.0, CompiliumConfig.MAX_QUALITY_BUDGET_OVERRIDE.getDefault());
        assertEquals(-1.0, CompiliumConfig.TAIL_LATENCY_WEIGHT_OVERRIDE.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_DIAGNOSTIC_THROTTLING.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_PARTICLES.getDefault());
        assertEquals(64, CompiliumConfig.MIN_ADAPTIVE_PARTICLE_BUDGET.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_DISTANCE.getDefault());
        assertEquals(0.50, CompiliumConfig.MIN_ADAPTIVE_ENTITY_DISTANCE.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_CLOUD_DISTANCE.getDefault());
        assertEquals(2, CompiliumConfig.MIN_ADAPTIVE_CLOUD_CHUNKS.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_SECTION_DISTANCE.getDefault());
        assertEquals(0.70, CompiliumConfig.MIN_ADAPTIVE_SECTION_SCALE.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_ENTITY_SHADOWS.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_BLOCK_ENTITY_DISTANCE.getDefault());
        assertEquals(0.55, CompiliumConfig.MIN_ADAPTIVE_BLOCK_ENTITY_SCALE.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_TEXTURE_ANIMATIONS.getDefault());
        assertEquals(4, CompiliumConfig.MAX_ADAPTIVE_TEXTURE_INTERVAL.getDefault());
        assertEquals(false, CompiliumConfig.ALLOW_ADAPTIVE_AMBIENT_TICKS.getDefault());
        assertEquals(0.35, CompiliumConfig.MIN_ADAPTIVE_AMBIENT_TICK_SCALE.getDefault());

        // Manual Rendering Trade-Offs
        assertEquals(0, CompiliumConfig.CONFIG_VERSION.getDefault());
        assertEquals(1.0, CompiliumConfig.ENTITY_RENDER_SCALE.getDefault());
        assertEquals(1.0, CompiliumConfig.HOSTILE_ENTITY_RENDER_SCALE.getDefault());
        assertEquals(1.0, CompiliumConfig.PASSIVE_ENTITY_RENDER_SCALE.getDefault());
        assertEquals(1.0, CompiliumConfig.AMBIENT_ENTITY_RENDER_SCALE.getDefault());
        assertEquals(1.0, CompiliumConfig.PROJECTILE_ENTITY_RENDER_SCALE.getDefault());
        assertEquals(1.0, CompiliumConfig.ITEM_ENTITY_RENDER_SCALE.getDefault());
        assertEquals(1.0, CompiliumConfig.MISC_ENTITY_RENDER_SCALE.getDefault());
        assertTrue(CompiliumConfig.ENTITY_DISTANCE_EXEMPTIONS.getDefault().isEmpty());
        assertEquals(false, CompiliumConfig.COSMETIC_PARTICLE_LIMIT.getDefault());
        assertEquals(128, CompiliumConfig.COSMETIC_PARTICLE_BUDGET.getDefault());
    }
}
