package com.soumyajit.compilium.diagnostics;

import java.util.Arrays;

/**
 * Pure frame-time statistics helper. Inputs and outputs are milliseconds (and FPS).
 * <p>
 * Exact definitions:
 * <ul>
 *   <li><b>Average FPS</b>: {@code (1000.0 * sampleCount) / sum(frameTimesMs)} (frame count divided by elapsed time).</li>
 *   <li><b>1% Low FPS</b>: {@code 1000.0 / mean(slowest k frames)} where {@code k = max(1, floor(n * 0.01))},
 *       requiring at least {@value #DEFAULT_MIN_SAMPLES_1_PCT} samples (otherwise {@code NaN}).</li>
 *   <li><b>0.1% Low FPS</b>: {@code 1000.0 / mean(slowest k frames)} where {@code k = max(1, floor(n * 0.001))},
 *       requiring at least {@value #DEFAULT_MIN_SAMPLES_01_PCT} samples (otherwise {@code NaN}).</li>
 *   <li><b>Percentiles (P95, P99, P99.9)</b>: nearest-rank {@code sorted[ceil(n * p) - 1]} frame times in ms,
 *       distinct from 1% / 0.1% low slow-frame averages.</li>
 * </ul>
 */
public final class FrameTimeStatistics {
    public static final int DEFAULT_MIN_SAMPLES_1_PCT = 100;
    public static final int DEFAULT_MIN_SAMPLES_01_PCT = 1000;

    private FrameTimeStatistics() { }

    public static Summary summarize(double[] samples, int count) {
        double[] scratch = new double[Math.max(1, count)];
        return summarizeInto(samples, count, scratch, DEFAULT_MIN_SAMPLES_1_PCT, DEFAULT_MIN_SAMPLES_01_PCT);
    }

    /**
     * Computes summary statistics using a caller-provided {@code scratchSort} buffer
     * (zero heap allocations when {@code scratchSort.length >= count}).
     */
    public static Summary summarizeInto(
            double[] samples,
            int count,
            double[] scratchSort,
            int minSamples1Pct,
            int minSamples01Pct
    ) {
        if (samples == null || count <= 0 || count > samples.length) {
            throw new IllegalArgumentException("invalid sample count");
        }
        if (scratchSort == null || scratchSort.length < count) {
            throw new IllegalArgumentException("scratchSort buffer too small");
        }
        double latestMs = samples[count - 1];
        double sum = 0.0D;
        for (int i = 0; i < count; i++) {
            double sample = samples[i];
            if (!Double.isFinite(sample) || sample <= 0.0D) {
                throw new IllegalArgumentException("frame times must be finite and positive");
            }
            scratchSort[i] = sample;
            sum += sample;
        }
        Arrays.sort(scratchSort, 0, count);
        double meanMs = sum / count;
        double averageFps = (1000.0D * count) / sum;
        // A headline requires a separate wall-clock window supplied by the recorder.
        double currentFps = Double.NaN;
        double medianMs = (count % 2 == 0)
                ? (scratchSort[count / 2 - 1] * 0.5D + scratchSort[count / 2] * 0.5D)
                : scratchSort[count / 2];
        double p95Ms = count >= 20 ? percentileSorted(scratchSort, count, 0.95D) : Double.NaN;
        double p99Ms = count >= 100 ? percentileSorted(scratchSort, count, 0.99D) : Double.NaN;
        double p999Ms = count >= 1000 ? percentileSorted(scratchSort, count, 0.999D) : Double.NaN;
        double worstMs = scratchSort[count - 1];

        double onePercentLowFps = count >= Math.max(DEFAULT_MIN_SAMPLES_1_PCT, minSamples1Pct)
                ? slowFractionLowFps(scratchSort, count, 0.01D)
                : Double.NaN;
        double pointOnePercentLowFps = count >= Math.max(DEFAULT_MIN_SAMPLES_01_PCT, minSamples01Pct)
                ? slowFractionLowFps(scratchSort, count, 0.001D)
                : Double.NaN;

        return new Summary(
                count,
                latestMs,
                currentFps,
                averageFps,
                meanMs,
                medianMs,
                p95Ms,
                p99Ms,
                p999Ms,
                worstMs,
                onePercentLowFps,
                pointOnePercentLowFps
        );
    }

    private static double percentileSorted(double[] sorted, int count, double p) {
        int idx = Math.min(count - 1, Math.max(0, (int) Math.ceil(count * p) - 1));
        return sorted[idx];
    }

    private static double slowFractionLowFps(double[] sorted, int count, double fraction) {
        int k = Math.max(1, (int) Math.floor(count * fraction));
        double slowSum = 0.0D;
        for (int i = count - k; i < count; i++) {
            slowSum += sorted[i];
        }
        double slowMeanMs = slowSum / k;
        return 1000.0D / slowMeanMs;
    }

    public record ExtendedSummary(
            Summary base,
            double totalDurationMs,
            int framesOver16Ms,
            int framesOver33Ms,
            int framesOver50Ms,
            int framesOver100Ms,
            int stutterCount,
            double stutterFrequencyPct
    ) { }

    public static ExtendedSummary summarizeExtended(double[] samples, int count) {
        double[] scratch = new double[Math.max(1, count)];
        Summary base = summarizeInto(samples, count, scratch, DEFAULT_MIN_SAMPLES_1_PCT, DEFAULT_MIN_SAMPLES_01_PCT);
        double durationMs = 0.0D;
        int over16 = 0;
        int over33 = 0;
        int over50 = 0;
        int over100 = 0;
        int stutters = 0;
        double stutterThresholdMs = Math.max(33.333D, base.medianMs() * 2.0D);
        for (int i = 0; i < count; i++) {
            double s = samples[i];
            durationMs += s;
            if (s > 16.667D) over16++;
            if (s > 33.333D) over33++;
            if (s > 50.0D) over50++;
            if (s > 100.0D) over100++;
            if (s > stutterThresholdMs) stutters++;
        }
        double stutterPct = (stutters * 100.0D) / count;
        return new ExtendedSummary(base, durationMs, over16, over33, over50, over100, stutters, stutterPct);
    }

    public record Summary(
            int sampleCount,
            double latestMs,
            double currentFps,
            double averageFps,
            double meanMs,
            double medianMs,
            double p95Ms,
            double p99Ms,
            double p999Ms,
            double worstMs,
            double onePercentLowFps,
            double pointOnePercentLowFps
    ) { }
}
