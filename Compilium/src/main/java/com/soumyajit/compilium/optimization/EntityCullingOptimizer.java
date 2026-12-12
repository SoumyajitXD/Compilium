package com.soumyajit.compilium.optimization;

/**
 * Zero-allocation helpers for entity frustum culling.
 * Computes inflated AABB bounds in-place as primitives to avoid per-entity AABB.inflate(0.5) heap allocations.
 */
public final class EntityCullingOptimizer {
    private static volatile boolean enabled;
    private static long avoidedAllocations;

    private EntityCullingOptimizer() { }

    public static void setEnabled(boolean value) { enabled = value; }
    public static boolean isEnabled() { return enabled; }

    /** Returns true if any bound is NaN or the inflated box has zero/negative size, matching AABB.hasNaN() || getSize() == 0. */
    public static boolean needsFallbackBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (Double.isNaN(minX) || Double.isNaN(minY) || Double.isNaN(minZ)
                || Double.isNaN(maxX) || Double.isNaN(maxY) || Double.isNaN(maxZ)) {
            return true;
        }
        return ((maxX - minX) + (maxY - minY) + (maxZ - minZ)) / 3.0D == 0.0D;
    }

    public static void recordAvoidedAllocation() {
        avoidedAllocations++;
    }

    public static long avoidedAllocations() { return avoidedAllocations; }
    public static void resetCounters() { avoidedAllocations = 0; }
}
