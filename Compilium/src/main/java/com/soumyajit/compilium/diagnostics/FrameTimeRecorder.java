package com.soumyajit.compilium.diagnostics;

/** Bounded ring buffer used only when explicitly surfaced by a future diagnostic command/export. */
public final class FrameTimeRecorder {
    private final double[] samples;
    private long lastNanos;
    private boolean anchored;
    private int next, count;
    public FrameTimeRecorder(int capacity) { if (capacity < 2) throw new IllegalArgumentException("capacity must be at least 2"); samples = new double[capacity]; }
    public void recordFrame() { recordNanos(System.nanoTime()); }
    /** Start a new recording window after diagnostics have been disabled. */
    public void reset() { anchored = false; next = 0; count = 0; }
    /** Returns the new interval in milliseconds, or NaN if no valid interval exists. */
    public double recordNanos(long nowNanos) {
        double intervalMs = Double.NaN;
        if (anchored) {
            // nanoTime has an arbitrary origin and may be negative. Subtraction also
            // handles its wraparound for intervals shorter than 292 years.
            long elapsed = nowNanos - lastNanos;
            if (elapsed > 0) {
                intervalMs = elapsed / 1_000_000.0;
                samples[next] = intervalMs;
                next = (next + 1) % samples.length;
                count = Math.min(count + 1, samples.length);
            }
        }
        lastNanos = nowNanos;
        anchored = true;
        return intervalMs;
    }
    public int sampleCount() { return count; }
    public double[] snapshot() {
        double[] snapshot = new double[count];
        int first = (next - count + samples.length) % samples.length;
        for (int i = 0; i < count; i++) snapshot[i] = samples[(first + i) % samples.length];
        return snapshot;
    }
}
