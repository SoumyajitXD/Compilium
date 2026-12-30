package com.soumyajit.compilium.server;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

final class ServerTickObserverTest {
    @Test
    void memoryFootprintIsStrictlyBoundedUnder4KiB() {
        ServerTickObserver observer = new ServerTickObserver();
        assertTrue(observer.estimatedMemoryBytes() < ServerTickObserver.MAX_MEMORY_BYTES,
                "Expected < 4096 bytes, got " + observer.estimatedMemoryBytes());
    }

    @Test
    void computesAccurateRollingEwmaVarianceTpsAndPercentilesOnDemand() {
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.1, 20, () -> 0.42);
        for (int i = 1; i <= 100; i++) {
            assertTrue(observer.recordTick(i));
        }

        assertEquals(100L, observer.getSampleCount());
        assertEquals(100, observer.getRingCount());
        assertEquals(1.0, observer.getMinTickMs(), 1e-9);
        assertEquals(100.0, observer.getMaxTickMs(), 1e-9);
        assertTrue(observer.getEwmaMspt() > 80.0 && observer.getEwmaMspt() < 100.0);
        assertTrue(observer.getEwmaVariance() > 0.0);
        assertTrue(observer.stddevMspt() > 0.0);
        assertTrue(observer.spreadMspt() > 0.0);
        assertTrue(observer.estimatedTps() < 20.0 && observer.estimatedTps() > 10.0);

        ServerTickObserver.PercentileSnapshot pct = observer.computePercentiles();
        assertEquals(100, pct.sampleCount());
        assertEquals(50.5, pct.p50Ms(), 1.0);
        assertEquals(95.05, pct.p95Ms(), 1.0);
        assertEquals(99.01, pct.p99Ms(), 1.0);
        assertEquals(pct.p50Ms(), observer.computeP50Ms(), 1e-9);
        assertEquals(pct.p95Ms(), observer.computeP95Ms(), 1e-9);
        assertEquals(pct.p99Ms(), observer.computeP99Ms(), 1e-9);
    }

    @Test
    void ringBufferWrapsWithoutGrowingAndWindowOverloadStaysAccurate() {
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.05, 20, () -> 0.30);
        // Fill ring with overloaded ticks
        for (int i = 0; i < ServerTickObserver.RING_CAPACITY; i++) {
            observer.recordTick(45.0);
        }
        assertEquals(ServerTickObserver.RING_CAPACITY, observer.getRingCount());
        assertEquals(ServerTickObserver.RING_CAPACITY, observer.getWindowOverloadCount());
        assertEquals(1.0, observer.windowOverloadRatio(), 1e-9);
        assertTrue(observer.isSustainedOverload(60));

        // Overwrite with healthy ticks
        for (int i = 0; i < ServerTickObserver.RING_CAPACITY; i++) {
            observer.recordTick(10.0);
        }
        assertEquals(ServerTickObserver.RING_CAPACITY, observer.getRingCount());
        assertEquals(0, observer.getWindowOverloadCount());
        assertEquals(0.0, observer.windowOverloadRatio(), 1e-9);
        assertEquals(0, observer.getConsecutiveOverloadTicks());
        assertEquals(ServerTickObserver.RING_CAPACITY, observer.getConsecutiveHealthyTicks());
    }

    @Test
    void rejectsNonFiniteNegativeAndAbsurdSamples() {
        ServerTickObserver observer = new ServerTickObserver();
        assertFalse(observer.recordTick(Double.NaN));
        assertFalse(observer.recordTick(Double.POSITIVE_INFINITY));
        assertFalse(observer.recordTick(Double.NEGATIVE_INFINITY));
        assertFalse(observer.recordTick(-1.0));
        assertFalse(observer.recordTick(ServerTickObserver.MAX_ACCEPTED_TICK_MS + 1.0));
        assertEquals(5L, observer.getRejectedCount());
        assertEquals(0L, observer.getSampleCount());
        assertEquals(20.0, observer.estimatedTps(), 1e-9);
        assertEquals(ServerTickObserver.PercentileSnapshot.EMPTY, observer.computePercentiles());
    }

    @Test
    void samplesHeapAtBoundedLowStrideAndClampsRatio() {
        AtomicInteger calls = new AtomicInteger();
        double[] values = {0.25, 1.8, -0.5, 0.70};
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.05, 20, () -> {
            int idx = Math.min(calls.getAndIncrement(), values.length - 1);
            return values[idx];
        });

        for (int i = 0; i < 60; i++) {
            observer.recordTick(15.0);
        }
        // Called on tick 1, tick 20, tick 40, tick 60
        assertEquals(4, calls.get());
        assertEquals(0.70, observer.getHeapUsageRatio(), 1e-9);

        observer.reset();
        assertEquals(0L, observer.getSampleCount());
        assertEquals(0, observer.getRingCount());
        assertEquals(0.0, observer.getHeapUsageRatio(), 1e-9);
        assertEquals(20.0, observer.estimatedTps(), 1e-9);
    }

    @Test
    void detectsTransientSpikeWithoutMarkingSustainedOverload() {
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.05, 20, () -> 0.30);
        for (int i = 0; i < 40; i++) {
            observer.recordTick(12.0);
        }
        assertEquals(0L, observer.getSpikeCount());
        assertTrue(observer.recordTick(95.0));
        assertTrue(observer.isLastTickWasSpike());
        assertEquals(1L, observer.getSpikeCount());
        assertEquals(1, observer.getConsecutiveOverloadTicks());
        assertFalse(observer.isSustainedOverload(10));
    }
}
