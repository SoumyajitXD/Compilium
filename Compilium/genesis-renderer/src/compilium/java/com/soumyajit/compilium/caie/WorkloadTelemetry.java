package com.soumyajit.compilium.caie;

import java.util.Arrays;

/** A bounded, thread-confined frame-interval window. Intervals are not GPU timings. */
public final class WorkloadTelemetry {
    public record Snapshot(int samples, double meanMs, double p95Ms, double p99Ms,
                           double varianceMs2, double stutterFraction, int rejected) {
        public boolean sufficient() { return samples >= 60 && rejected <= samples / 10; }
    }

    private final double[] samples;
    private int size, next, rejected;
    public WorkloadTelemetry(int capacity) {
        if (capacity < 60 || capacity > 4096) throw new IllegalArgumentException("invalid capacity");
        samples = new double[capacity];
    }
    public boolean record(double ms) {
        if (!Double.isFinite(ms) || ms <= 0 || ms > 10000) { if (rejected < Integer.MAX_VALUE) rejected++; return false; }
        samples[next] = ms;
        next = (next + 1) % samples.length;
        if (size < samples.length) size++;
        return true;
    }
    /** Call outside the per-frame recording path; sorting uses a bounded temporary array. */
    public Snapshot snapshot() {
        if (size == 0) return new Snapshot(0, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, rejected);
        double[] copy = Arrays.copyOf(samples, size);
        double mean = 0, m2 = 0;
        for (int i = 0; i < size; i++) {
            double d = copy[i] - mean; mean += d / (i + 1); m2 += d * (copy[i] - mean);
        }
        Arrays.sort(copy);
        // Stutters are frame intervals above twice the median and at least 50 ms.
        double threshold = Math.max(50, copy[(size - 1) / 2] * 2);
        int stutters = 0;
        for (double value : copy) if (value > threshold) stutters++;
        return new Snapshot(size, mean, copy[(int)Math.ceil(size * .95) - 1],
                copy[(int)Math.ceil(size * .99) - 1], m2 / size, (double)stutters / size, rejected);
    }
    public void reset() { size = next = rejected = 0; }
}
