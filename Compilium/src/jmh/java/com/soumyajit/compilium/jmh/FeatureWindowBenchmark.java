package com.soumyajit.compilium.jmh;

import com.soumyajit.compilium.caie.FeaturePipeline;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import java.util.SplittableRandom;

/** Measures the production feature ring and extractor with deterministic synthetic frame intervals. */
public class FeatureWindowBenchmark {
    @State(Scope.Thread)
    public static class Trace {
        @Param({"lowRate", "mixed", "highRate"})
        public String pacing;

        private static final int TRACE_LENGTH = 8192;
        private static final int WINDOW_COUNT = 64;
        final double[] intervals = new double[TRACE_LENGTH];
        final FeaturePipeline[] windows = new FeaturePipeline[WINDOW_COUNT];
        final FeaturePipeline live = new FeaturePipeline(512);
        int step;

        @Setup
        public void populate() {
            SplittableRandom rng = new SplittableRandom(839215);
            double baseMs = switch (pacing) {
                case "lowRate" -> 180.0;
                case "mixed" -> 16.0;
                case "highRate" -> 5.8;
                default -> throw new IllegalArgumentException(pacing);
            };
            int size = switch (pacing) {
                case "lowRate" -> 60;
                case "mixed" -> 120;
                default -> 512;
            };
            for (int i = 0; i < intervals.length; i++) {
                double multiplier = i % 89 < 3 ? 1.9 : 1.0;
                intervals[i] = baseMs * multiplier * rng.nextDouble(0.85, 1.15);
            }
            for (int i = 0; i < windows.length; i++) {
                FeaturePipeline pipeline = windows[i] = new FeaturePipeline(512);
                int offset = 127 * i;
                for (int j = 0; j < size; j++) {
                    pipeline.recordFrame(intervals[(offset + j) % TRACE_LENGTH]);
                }
            }
        }
    }

    @Benchmark
    public boolean observe(Trace trace) {
        return trace.live.recordFrame(trace.intervals[trace.step++ & (Trace.TRACE_LENGTH - 1)]);
    }

    @Benchmark
    public FeaturePipeline.MutableFeatures extract(Trace trace) {
        FeaturePipeline pipeline = trace.windows[trace.step++ & (Trace.WINDOW_COUNT - 1)];
        return pipeline.extractMutable(1000.0 / 150, 70, 50, 10, 0.2, 0.5, 0, false, 0.85);
    }
}
