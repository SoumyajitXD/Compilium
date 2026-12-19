package com.soumyajit.compilium.diagnostics;

import java.util.Objects;

/**
 * Bounded, non-blocking asynchronous OpenGL timer query ring ({@code GL_TIME_ELAPSED}).
 * <p>
 * Measures GPU command execution time in milliseconds without blocking the render thread
 * or forcing {@code glFinish()}. Distinguishes GPU execution time from GPU utilization %
 * and CPU/wall-clock frame interval.
 */
public final class GpuTimerQueryRing {
    public static final int DEFAULT_RING_SIZE = 4;

    public enum Capability {
        UNKNOWN,
        SUPPORTED,
        UNSUPPORTED
    }

    public interface GlBackend {
        boolean isTimerQuerySupported();
        int getQueryCounterBits();
        int genQuery();
        void deleteQuery(int queryId);
        void beginTimeElapsed(int queryId);
        void endTimeElapsed();
        boolean isResultAvailable(int queryId);
        long getResultNanos(int queryId);
        /** Returns true if another renderer already has an active GL_TIME_ELAPSED query on this context. */
        default boolean hasActiveTimeElapsedQuery() { return false; }
    }

    private final GlBackend backend;
    private final int[] queryIds;
    private final boolean[] inFlight;
    private final long[] issuedAtNanos;
    private Capability capability = Capability.UNKNOWN;
    private boolean initialized;
    private boolean frameActive;
    private int writeIndex;
    private double latestGpuMs = Double.NaN;
    private long latestIssuedAtNanos;
    private double emaGpuMs = Double.NaN;
    private String unsupportedReason = "unsupported";
    private long completedSamples;
    private long saturatedSkips;
    private long conflictSkips;
    private long invalidSamples;

    public GpuTimerQueryRing(GlBackend backend) {
        this(backend, DEFAULT_RING_SIZE);
    }

    public GpuTimerQueryRing(GlBackend backend, int ringSize) {
        if (ringSize < 2 || ringSize > 16) {
            throw new IllegalArgumentException("ringSize must be in [2, 16]");
        }
        this.backend = Objects.requireNonNull(backend, "backend");
        this.queryIds = new int[ringSize];
        this.inFlight = new boolean[ringSize];
        this.issuedAtNanos = new long[ringSize];
    }

    public void initialize() {
        if (initialized) return;
        initialized = true;
        try {
            if (!backend.isTimerQuerySupported()) {
                capability = Capability.UNSUPPORTED;
                unsupportedReason = "unsupported";
                return;
            }
            if (backend.getQueryCounterBits() <= 0) {
                capability = Capability.UNSUPPORTED;
                unsupportedReason = "0 timer bits";
                return;
            }
            for (int i = 0; i < queryIds.length; i++) {
                queryIds[i] = backend.genQuery();
                inFlight[i] = false;
            }
            capability = Capability.SUPPORTED;
        } catch (Throwable t) {
            capability = Capability.UNSUPPORTED;
            unsupportedReason = "init error";
            dispose();
        }
    }

    public void beginFrame() {
        beginFrame(System.nanoTime());
    }

    void beginFrame(long now) {
        if (!initialized) {
            initialize();
        }
        if (capability != Capability.SUPPORTED || frameActive) {
            return;
        }
        // Poll oldest/completed queries without blocking.
        pollCompletedQueries();
        if (inFlight[writeIndex]) {
            // Ring full (GPU > ringSize frames behind); skip issuing a new query rather than blocking.
            saturatedSkips++;
            return;
        }
        if (backend.hasActiveTimeElapsedQuery()) {
            // Another renderer (e.g., Oculus/profiler) owns an active GL_TIME_ELAPSED query; never collide.
            conflictSkips++;
            return;
        }
        backend.beginTimeElapsed(queryIds[writeIndex]);
        issuedAtNanos[writeIndex] = now;
        frameActive = true;
    }

    public void endFrame() {
        if (!frameActive) {
            return;
        }
        backend.endTimeElapsed();
        inFlight[writeIndex] = true;
        writeIndex = (writeIndex + 1) % queryIds.length;
        frameActive = false;
    }

    private void pollCompletedQueries() {
        for (int offset = 0; offset < queryIds.length; offset++) {
            int idx = (writeIndex + offset) % queryIds.length;
            if (!inFlight[idx]) continue;
            if (!backend.isResultAvailable(queryIds[idx])) {
                // Keep in-order polling; do not block waiting for GPU.
                break;
            }
            long nanos = backend.getResultNanos(queryIds[idx]);
            inFlight[idx] = false;
            if (nanos > 0L && nanos < 10_000_000_000L) {
                double ms = nanos / 1_000_000.0D;
                latestGpuMs = ms;
                latestIssuedAtNanos = issuedAtNanos[idx];
                emaGpuMs = Double.isFinite(emaGpuMs) ? (emaGpuMs * 0.85D + ms * 0.15D) : ms;
                completedSamples++;
            } else {
                invalidSamples++;
            }
        }
    }

    public void dispose() {
        if (frameActive) backend.endTimeElapsed();
        frameActive = false;
        writeIndex = 0;
        latestIssuedAtNanos = 0;
        for (int i = 0; i < queryIds.length; i++) {
            if (queryIds[i] != 0) {
                try {
                    backend.deleteQuery(queryIds[i]);
                } catch (Throwable ignored) {
                }
                queryIds[i] = 0;
            }
            inFlight[i] = false;
        }
        initialized = false;
        latestGpuMs = Double.NaN;
        emaGpuMs = Double.NaN;
    }

    public Capability capability() { return capability; }
    public double latestGpuMs() { return latestGpuMs; }
    public long latestIssuedAtNanos() { return latestIssuedAtNanos; }
    public double emaGpuMs() { return emaGpuMs; }
    public String unsupportedReason() { return unsupportedReason; }
    public long completedSamples() { return completedSamples; }
    public long saturatedSkips() { return saturatedSkips; }
    public long conflictSkips() { return conflictSkips; }
    public long invalidSamples() { return invalidSamples; }

    public String formatHudLine(long now) {
        if (capability != Capability.SUPPORTED) {
            return "GPU: N/A (" + unsupportedReason + ")";
        }
        long age = now - latestIssuedAtNanos;
        if (!Double.isFinite(emaGpuMs) || age < 0L || age >= 2_000_000_000L) {
            return "GPU: -- ms (GL timer)";
        }
        return String.format(java.util.Locale.ROOT, "GPU: %.1f ms (GL timer)", emaGpuMs);
    }
}
