package com.soumyajit.compilium.ml;

/**
 * High-level runtime workload classification produced by CAML.
 * Pure Java, zero external dependencies, side-safe.
 */
public enum WorkloadCategory {
    RENDER_BOUND,
    CHUNK_BOUND,
    ENTITY_HEAVY,
    MEMORY_PRESSURE,
    SERVER_TICK_BOUND,
    TRANSIENT_LOADING,
    STABLE,
    UNKNOWN;

    private static final WorkloadCategory[] VALUES = values();
    public static final int COUNT = VALUES.length;

    /**
     * Zero-allocation lookup by ordinal; returns {@link #UNKNOWN} for out-of-range indices.
     */
    public static WorkloadCategory fromOrdinal(int ordinal) {
        if (ordinal < 0 || ordinal >= VALUES.length) {
            return UNKNOWN;
        }
        return VALUES[ordinal];
    }
}
