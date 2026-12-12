package com.soumyajit.compilium.optimization;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HorizontalVerticalCullingTest {
    @AfterEach
    void tearDown() {
        EntityDistanceOptimizer.resetAll();
        BlockEntityDistanceOptimizer.setMaxDistanceCulling(false, 64, 32);
    }

    @Test
    void entityHorizontalAndVerticalBoundsRespectAabbClamping() {
        // Camera at (0, 64, 0), limits: 64 horizontal (4096 sq), 32 vertical
        double hSq = 64.0D * 64.0D;
        double v = 32.0D;

        // Small entity at (64, 64, 0) -> inside
        assertTrue(EntityDistanceOptimizer.isWithinHorizontalVerticalBounds(
                63.5, 64.0, -0.5, 64.5, 66.0, 0.5, 0.0, 64.0, 0.0, hSq, v));

        // Small entity at (65.5, 64, 0) -> minX=65.0 > 64 -> culled
        assertFalse(EntityDistanceOptimizer.isWithinHorizontalVerticalBounds(
                65.0, 64.0, -0.5, 66.0, 66.0, 0.5, 0.0, 64.0, 0.0, hSq, v));

        // Vertical boundary: 32 blocks above -> inside; 33 blocks above -> culled
        assertTrue(EntityDistanceOptimizer.isWithinHorizontalVerticalBounds(
                0.0, 96.0, 0.0, 1.0, 98.0, 1.0, 0.0, 64.0, 0.0, hSq, v));
        assertFalse(EntityDistanceOptimizer.isWithinHorizontalVerticalBounds(
                0.0, 97.0, 0.0, 1.0, 99.0, 1.0, 0.0, 64.0, 0.0, hSq, v));

        // Large entity whose center is at x=70, but AABB extends to x=62 -> NOT culled
        assertTrue(EntityDistanceOptimizer.isWithinHorizontalVerticalBounds(
                62.0, 64.0, -4.0, 78.0, 72.0, 4.0, 0.0, 64.0, 0.0, hSq, v));
    }

    @Test
    void blockEntityHorizontalVerticalBoundaries() {
        BlockEntityDistanceOptimizer.setMaxDistanceCulling(true, 64, 32);
        assertTrue(BlockEntityDistanceOptimizer.isMaxDistanceCullingEnabled());
        assertTrue(BlockEntityDistanceOptimizer.isWithinHorizontalVertical(63, 64, 0, 0.0, 64.0, 0.0));
        assertFalse(BlockEntityDistanceOptimizer.isWithinHorizontalVertical(65, 64, 0, 0.0, 64.0, 0.0));
        assertTrue(BlockEntityDistanceOptimizer.isWithinHorizontalVertical(0, 95, 0, 0.0, 64.0, 0.0));
        assertFalse(BlockEntityDistanceOptimizer.isWithinHorizontalVertical(0, 97, 0, 0.0, 64.0, 0.0));
    }
}
