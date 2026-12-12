package com.soumyajit.compilium.diagnostics;

import java.util.Arrays;

/** Pure statistics helper. Inputs and outputs are milliseconds. */
public final class FrameTimeStatistics {
    private FrameTimeStatistics() { }
    public static Summary summarize(double[] samples, int count) {
        if (count <= 0 || count > samples.length) throw new IllegalArgumentException("invalid sample count");
        double[] sorted = Arrays.copyOf(samples, count);
        Arrays.sort(sorted);
        double sum = 0;
        for (double sample : sorted) {
            if (!Double.isFinite(sample) || sample <= 0) throw new IllegalArgumentException("frame times must be finite and positive");
            sum += sample;
        }
        double median = count % 2 == 0 ? sorted[count / 2 - 1] / 2 + sorted[count / 2] / 2 : sorted[count / 2];
        return new Summary(sum / count, median, percentile(sorted, 0.95), percentile(sorted, 0.99), sorted[count - 1]);
    }
    private static double percentile(double[] sorted, double p) { return sorted[Math.min(sorted.length - 1, (int) Math.ceil(sorted.length * p) - 1)]; }
    public record Summary(double meanMs, double medianMs, double p95Ms, double p99Ms, double worstMs) { }
}
