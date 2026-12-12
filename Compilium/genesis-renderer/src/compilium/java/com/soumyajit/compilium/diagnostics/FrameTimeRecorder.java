package com.soumyajit.compilium.diagnostics;

/**
 * Bounded primitive ring buffer for rendered-frame interval telemetry.
 * Steady-state {@link #recordNanos(long)} and {@link #copyRecent(int, double[])}
 * perform zero heap allocations and require no locks on the render thread.
 */
public final class FrameTimeRecorder {
    private final double[] samples;
    private final long[] timestampsNanos;
    private long lastNanos;
    private boolean anchored;
    private int next;
    private int count;
    private double latestMs = Double.NaN;

    public FrameTimeRecorder(int capacity) {
        if (capacity < 2) {
            throw new IllegalArgumentException("capacity must be at least 2");
        }
        this.samples = new double[capacity];
        this.timestampsNanos = new long[capacity];
    }

    public int capacity() {
        return samples.length;
    }

    public void recordFrame() {
        recordNanos(System.nanoTime());
    }

    /**
     * Clears history and the frame-to-frame anchor.
     * Used across pauses, loading overlays, or inactive-window transitions so
     * non-gameplay stalls are not recorded as rendered frame intervals.
     */
    public void markDiscontinuity() { reset(); }

    /** Start a fresh recording window (e.g. world/dimension transition or disable). */
    public void reset() {
        anchored = false;
        next = 0;
        count = 0;
        latestMs = Double.NaN;
    }

    /**
     * Records a new rendered-frame timestamp in nanoseconds.
     * Returns the interval in milliseconds, or {@code NaN} for the anchor sample
     * or invalid non-positive intervals.
     */
    public double recordNanos(long nowNanos) {
        double intervalMs = Double.NaN;
        if (anchored) {
            long elapsed = nowNanos - lastNanos;
            if (elapsed > 0L) {
                intervalMs = elapsed / 1_000_000.0D;
                samples[next] = intervalMs;
                timestampsNanos[next] = nowNanos;
                next = (next + 1) % samples.length;
                if (count < samples.length) {
                    count++;
                }
                latestMs = intervalMs;
            } else {

                // Reject duplicate and backward timestamps without changing the valid anchor.
                return Double.NaN;
            }
        }
        lastNanos = nowNanos;
        anchored = true;
        return intervalMs;
    }

    /** Aggregate frame rate over recent wall-clock render-tick intervals. Call on
     * snapshot refresh, not per frame. Returns NaN for stale or insufficient data.
     * Interval endpoints define membership; the oldest interval can straddle the window.
     */
    public double windowedFps(long nowNanos, long windowNanos) {
        if (!anchored || count == 0 || windowNanos <= 0) return Double.NaN;
        long age = nowNanos - lastNanos;
        if (age < 0 || age > windowNanos) return Double.NaN;
        double sumMs = 0.0;
        int n = 0;
        for (int i = 0; i < count; i++) {
            int idx = (next - 1 - i + samples.length) % samples.length;
            long sampleAge = nowNanos - timestampsNanos[idx];
            if (sampleAge < 0 || sampleAge > windowNanos) break;
            sumMs += samples[idx];
            n++;
        }
        // A very slow frame can be the only endpoint in the time window even
        // after the recorder has warmed up; a full ring can cover less than
        // half a second at extremely high rates. Neither should wait forever.
        boolean slowFrame = n == 1 && count >= 2 && sumMs >= windowNanos / 1_000_000.0;
        boolean fullRing = n == samples.length && count == samples.length;
        return ((n >= 2 && (sumMs >= Math.min(500.0, windowNanos / 2_000_000.0) || fullRing)) || slowFrame)
                ? 1000.0 * n / sumMs : Double.NaN;
    }
    public int sampleCount() {
        return count;
    }

    public double latestMs() {
        return latestMs;
    }

    /**
     * Copies up to {@code maxSamples} most recent intervals in chronological order
     * into {@code dest} without allocating.
     *
     * @return number of samples written to {@code dest}
     */
    public int copyRecent(int maxSamples, double[] dest) {
        if (maxSamples <= 0 || count == 0 || dest == null || dest.length == 0) {
            return 0;
        }
        int n = Math.min(Math.min(count, maxSamples), dest.length);
        int start = (next - n + samples.length) % samples.length;
        int firstPart = Math.min(n, samples.length - start);
        System.arraycopy(samples, start, dest, 0, firstPart);
        int remaining = n - firstPart;
        if (remaining > 0) {
            System.arraycopy(samples, 0, dest, firstPart, remaining);
        }
        return n;
    }

    /**
     * Copies recent intervals whose timestamps fall within the last {@code seconds}
     * relative to {@code nowNanos} in chronological order without allocating.
     */
    public int copyWithinSeconds(int seconds, long nowNanos, double[] dest) {
        if (seconds <= 0 || count == 0 || dest == null || dest.length == 0) {
            return 0;
        }
        long cutoffNanos = nowNanos - (seconds * 1_000_000_000L);
        int oldest = (next - count + samples.length) % samples.length;
        int matchedStart = -1;
        int matchedCount = 0;
        for (int i = 0; i < count; i++) {
            int idx = (oldest + i) % samples.length;
            if (timestampsNanos[idx] >= cutoffNanos) {
                matchedStart = idx;
                matchedCount = count - i;
                break;
            }
        }
        if (matchedCount <= 0) {
            return 0;
        }
        int toCopy = Math.min(matchedCount, dest.length);
        int skip = matchedCount - toCopy;
        int start = (matchedStart + skip) % samples.length;
        int firstPart = Math.min(toCopy, samples.length - start);
        System.arraycopy(samples, start, dest, 0, firstPart);
        int remaining = toCopy - firstPart;
        if (remaining > 0) {
            System.arraycopy(samples, 0, dest, firstPart, remaining);
        }
        return toCopy;
    }

    public double[] snapshot() {
        double[] snapshot = new double[count];
        copyRecent(count, snapshot);
        return snapshot;
    }
}
