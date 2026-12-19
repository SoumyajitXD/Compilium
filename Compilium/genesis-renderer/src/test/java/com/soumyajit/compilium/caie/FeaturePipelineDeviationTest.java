package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FeaturePipelineDeviationTest {
    @Test
    void rollingDeviationMatchesFullSortForTiesAndWrappedWindows() {
        SplittableRandom rng = new SplittableRandom(3105);
        for (int capacity : new int[] {32, 61, 512, 2048}) {
            FeaturePipeline pipeline = new FeaturePipeline(capacity);
            double[] ring = new double[capacity];
            for (int i = 0; i < capacity * 2; i++) {
                double sample = i % 19 == 0 ? 400 : i % 3 == 0 ? 7 : rng.nextDouble(2, 26);
                pipeline.recordFrame(sample);
                ring[i % capacity] = sample;
                if (i % 7 != 0 && i != capacity - 1) continue;
                int count = Math.min(capacity, i + 1);
                double[] sorted = Arrays.copyOf(ring, count);
                Arrays.sort(sorted);
                double median = sorted[count / 2];
                for (int j = 0; j < count; j++) {
                    sorted[j] = Math.abs(sorted[j] - median);
                }
                Arrays.sort(sorted);
                assertEquals(sorted[count / 2], pipeline.extractMutable(6.67, 0, 0, 0, 0,
                        0.25, 0, false, 1).madMs(), "capacity=" + capacity + ", sample=" + i);
            }
        }
    }
}
