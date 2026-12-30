package com.soumyajit.compilium.ml;

import java.util.Arrays;

/**
 * Fixed-size reusable primitive feature vector for zero-allocation steady-state hot paths.
 * Defines canonical feature slot layouts for both client and server CAML predictors.
 */
public final class FeatureVector {
    // Client-side canonical feature layout (12 features)
    public static final int IDX_FRAME_TIME_MS = 0;
    public static final int IDX_FRAME_EWMA_MS = 1;
    public static final int IDX_FRAME_SPREAD_MS = 2;
    public static final int IDX_CHUNK_ACTIVITY = 3;
    public static final int IDX_ENTITY_PRESSURE = 4;
    public static final int IDX_PARTICLE_PRESSURE = 5;
    public static final int IDX_GUI_OPEN = 6;
    public static final int IDX_HEAP_PRESSURE = 7;
    public static final int IDX_GC_PAUSE_MS = 8;
    public static final int IDX_SHADER_ACTIVE = 9;
    public static final int IDX_SERVER_TICK_RATIO = 10;
    public static final int IDX_FRAME_DELTA_MS = 11;
    public static final int CLIENT_FEATURE_COUNT = 12;

    // Server-side canonical feature layout (6 features)
    public static final int SRV_IDX_TICK_TIME_MS = 0;
    public static final int SRV_IDX_TICK_EWMA_MS = 1;
    public static final int SRV_IDX_TICK_SPREAD_MS = 2;
    public static final int SRV_IDX_ENTITY_PRESSURE = 3;
    public static final int SRV_IDX_CHUNK_PRESSURE = 4;
    public static final int SRV_IDX_HEAP_PRESSURE = 5;
    public static final int SERVER_FEATURE_COUNT = 6;

    private final double[] values;
    private double rawTargetMs;
    private boolean valid;

    public FeatureVector(int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("FeatureVector size must be > 0, got " + size);
        }
        this.values = new double[size];
        this.rawTargetMs = 0.0;
        this.valid = false;
    }

    public static FeatureVector forClient() {
        return new FeatureVector(CLIENT_FEATURE_COUNT);
    }

    public static FeatureVector forServer() {
        return new FeatureVector(SERVER_FEATURE_COUNT);
    }

    /**
     * Populates canonical client features without allocating.
     */
    public void setClientFeatures(
            double frameTimeMs,
            double frameEwmaMs,
            double frameSpreadMs,
            double chunkActivity,
            double entityPressure,
            double particlePressure,
            boolean guiOpen,
            double heapPressure,
            double gcPauseMs,
            boolean shaderActive,
            double serverTickRatio
    ) {
        if (values.length < CLIENT_FEATURE_COUNT) {
            throw new IllegalStateException("FeatureVector size " + values.length + " < " + CLIENT_FEATURE_COUNT);
        }
        values[IDX_FRAME_TIME_MS] = frameTimeMs;
        values[IDX_FRAME_EWMA_MS] = frameEwmaMs;
        values[IDX_FRAME_SPREAD_MS] = frameSpreadMs;
        values[IDX_CHUNK_ACTIVITY] = chunkActivity;
        values[IDX_ENTITY_PRESSURE] = entityPressure;
        values[IDX_PARTICLE_PRESSURE] = particlePressure;
        values[IDX_GUI_OPEN] = guiOpen ? 1.0 : 0.0;
        values[IDX_HEAP_PRESSURE] = heapPressure;
        values[IDX_GC_PAUSE_MS] = gcPauseMs;
        values[IDX_SHADER_ACTIVE] = shaderActive ? 1.0 : 0.0;
        values[IDX_SERVER_TICK_RATIO] = serverTickRatio;
        values[IDX_FRAME_DELTA_MS] = frameTimeMs - frameEwmaMs;
        this.rawTargetMs = frameTimeMs;
        this.valid = isFinite();
    }

    /**
     * Populates canonical server features without allocating.
     */
    public void setServerFeatures(
            double tickTimeMs,
            double tickEwmaMs,
            double tickSpreadMs,
            double entityPressure,
            double chunkPressure,
            double heapPressure
    ) {
        if (values.length < SERVER_FEATURE_COUNT) {
            throw new IllegalStateException("FeatureVector size " + values.length + " < " + SERVER_FEATURE_COUNT);
        }
        values[SRV_IDX_TICK_TIME_MS] = tickTimeMs;
        values[SRV_IDX_TICK_EWMA_MS] = tickEwmaMs;
        values[SRV_IDX_TICK_SPREAD_MS] = tickSpreadMs;
        values[SRV_IDX_ENTITY_PRESSURE] = entityPressure;
        values[SRV_IDX_CHUNK_PRESSURE] = chunkPressure;
        values[SRV_IDX_HEAP_PRESSURE] = heapPressure;
        this.rawTargetMs = tickTimeMs;
        this.valid = isFinite();
    }

    public int size() {
        return values.length;
    }

    public double get(int index) {
        return values[index];
    }

    public void set(int index, double value) {
        values[index] = value;
    }

    /**
     * Direct backing array access for zero-allocation hot loops.
     * Callers must not retain or resize this array.
     */
    public double[] rawArray() {
        return values;
    }

    public double getRawTargetMs() {
        return rawTargetMs;
    }

    public void setRawTargetMs(double rawTargetMs) {
        this.rawTargetMs = rawTargetMs;
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public boolean isFinite() {
        for (int i = 0; i < values.length; i++) {
            if (!Double.isFinite(values[i])) {
                return false;
            }
        }
        return Double.isFinite(rawTargetMs);
    }

    public void copyFrom(FeatureVector other) {
        int len = Math.min(this.values.length, other.values.length);
        System.arraycopy(other.values, 0, this.values, 0, len);
        this.rawTargetMs = other.rawTargetMs;
        this.valid = other.valid;
    }

    public void clear() {
        Arrays.fill(values, 0.0);
        this.rawTargetMs = 0.0;
        this.valid = false;
    }

    /**
     * Conservative 64-bit HotSpot heap footprint estimate in bytes.
     */
    public long estimatedMemoryBytes() {
        // Object header (16) + ref (8) + double (8) + boolean padded (8) + array header (16) + elements
        return 40L + 16L + ((long) values.length * 8L);
    }
}
