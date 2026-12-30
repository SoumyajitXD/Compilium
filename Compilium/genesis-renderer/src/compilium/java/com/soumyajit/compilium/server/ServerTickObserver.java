package com.soumyajit.compilium.server;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.DoubleSupplier;

/**
 * Ultra-lightweight, O(1)-per-tick, zero-steady-state-allocation server tick observer.
 * <p>
 * Maintains a fixed-size ring buffer ({@value #RING_CAPACITY} samples) plus a pre-allocated
 * scratch sort buffer used <em>only</em> when percentiles are queried on demand.
 * Total retained memory is strictly bounded below 4 KiB.
 * <p>
 * Pure Java with zero Minecraft client, OpenGL, LWJGL, or rendering dependencies.
 */
public final class ServerTickObserver {
    /** Fixed ring-buffer length (128 ticks = 6.4 s at 20 TPS). */
    public static final int RING_CAPACITY = 128;
    /** Default EWMA smoothing factor (alpha = 0.05 ≈ 20-tick effective responsiveness). */
    public static final double DEFAULT_EWMA_ALPHA = 0.05;
    /** Default target tick time threshold in milliseconds. */
    public static final double DEFAULT_TARGET_MSPT = 40.0;
    /** Vanilla Minecraft tick budget at 20 TPS. */
    public static final double VANILLA_TICK_BUDGET_MS = 50.0;
    /** Default stride (in ticks) between cheap JVM heap checks. */
    public static final int DEFAULT_HEAP_SAMPLE_STRIDE = 20;
    /** Maximum reasonable single-tick duration accepted into EWMA to guard against OS sleep artifacts. */
    public static final double MAX_ACCEPTED_TICK_MS = 60_000.0;
    /** Hard upper bound on memory footprint in bytes verified by unit tests. */
    public static final long MAX_MEMORY_BYTES = 4096L;

    /** Immutable percentile snapshot computed on demand (never on the per-tick hot path). */
    public record PercentileSnapshot(double p50Ms, double p95Ms, double p99Ms, int sampleCount) {
        public static final PercentileSnapshot EMPTY = new PercentileSnapshot(0.0, 0.0, 0.0, 0);
    }

    private final double[] ring = new double[RING_CAPACITY];
    private final double[] scratchSort = new double[RING_CAPACITY];
    private final boolean[] overloadRing = new boolean[RING_CAPACITY];
    private final DoubleSupplier heapRatioSupplier;

    private double ewmaAlpha;
    private double targetMspt;
    private int heapSampleStride;

    private int ringHead;
    private int ringCount;
    private int windowOverloadCount;

    private long sampleCount;
    private long rejectedCount;
    private long spikeCount;
    private int consecutiveOverloadTicks;
    private int consecutiveHealthyTicks;

    private double lastTickMs;
    private double ewmaMspt;
    private double ewmaVariance;
    private double minTickMs;
    private double maxTickMs;
    private double heapUsageRatio;
    private boolean hasEwma;
    private boolean lastTickWasSpike;
    private boolean lastTickWasOverloaded;

    public ServerTickObserver() {
        this(DEFAULT_TARGET_MSPT, DEFAULT_EWMA_ALPHA, DEFAULT_HEAP_SAMPLE_STRIDE, ServerTickObserver::readJvmHeapRatio);
    }

    public ServerTickObserver(double targetMspt) {
        this(targetMspt, DEFAULT_EWMA_ALPHA, DEFAULT_HEAP_SAMPLE_STRIDE, ServerTickObserver::readJvmHeapRatio);
    }

    public ServerTickObserver(
            double targetMspt,
            double ewmaAlpha,
            int heapSampleStride,
            DoubleSupplier heapRatioSupplier
    ) {
        setTargetMspt(targetMspt);
        setEwmaAlpha(ewmaAlpha);
        setHeapSampleStride(heapSampleStride);
        this.heapRatioSupplier = Objects.requireNonNull(heapRatioSupplier, "heapRatioSupplier");
        reset();
    }

    /**
     * Records one logical server tick duration in milliseconds.
     * Strictly O(1) time and zero heap allocations on steady state.
     *
     * @return {@code true} if the sample was valid and recorded; {@code false} if rejected.
     */
    public boolean recordTick(double tickMs) {
        if (!Double.isFinite(tickMs) || tickMs < 0.0 || tickMs > MAX_ACCEPTED_TICK_MS) {
            rejectedCount++;
            return false;
        }

        sampleCount++;
        lastTickMs = tickMs;

        double prevEwma = ewmaMspt;
        if (!hasEwma) {
            ewmaMspt = tickMs;
            ewmaVariance = 0.0;
            minTickMs = tickMs;
            maxTickMs = tickMs;
            hasEwma = true;
        } else {
            double delta = tickMs - prevEwma;
            double nextEwma = prevEwma + ewmaAlpha * delta;
            ewmaMspt = nextEwma;
            // Exponentially weighted variance (numerically stable, non-negative)
            double nextVar = (1.0 - ewmaAlpha) * (ewmaVariance + ewmaAlpha * delta * delta);
            ewmaVariance = nextVar >= 0.0 && Double.isFinite(nextVar) ? nextVar : 0.0;
            if (tickMs < minTickMs) minTickMs = tickMs;
            if (tickMs > maxTickMs) maxTickMs = tickMs;
        }

        boolean overloaded = tickMs >= targetMspt;
        double spikeThreshold = spikeThresholdMs(prevEwma, hasEwma && sampleCount > 1);
        boolean spike = tickMs >= spikeThreshold;

        lastTickWasOverloaded = overloaded;
        lastTickWasSpike = spike;

        if (spike) {
            spikeCount++;
        }

        if (overloaded) {
            consecutiveOverloadTicks++;
            consecutiveHealthyTicks = 0;
        } else {
            consecutiveOverloadTicks = 0;
            consecutiveHealthyTicks++;
        }

        // Fixed O(1) ring buffer update with running window overload count
        if (ringCount == RING_CAPACITY && overloadRing[ringHead]) {
            windowOverloadCount--;
        }
        ring[ringHead] = tickMs;
        overloadRing[ringHead] = overloaded;
        if (overloaded) {
            windowOverloadCount++;
        }
        ringHead = (ringHead + 1) & (RING_CAPACITY - 1);
        if (ringCount < RING_CAPACITY) {
            ringCount++;
        }

        // Low-stride heap utilization sampling (e.g. every 20 ticks = 1 s at 20 TPS)
        if (sampleCount == 1L || (sampleCount % heapSampleStride) == 0L) {
            sampleHeap();
        }

        return true;
    }

    /** Explicitly refreshes the cached heap ratio (safe to call from low-frequency diagnostics). */
    public double sampleHeap() {
        double raw;
        try {
            raw = heapRatioSupplier.getAsDouble();
        } catch (Throwable ignored) {
            return heapUsageRatio;
        }
        if (Double.isFinite(raw)) {
            heapUsageRatio = Math.max(0.0, Math.min(1.0, raw));
        }
        return heapUsageRatio;
    }

    /** Resets all rolling metrics, counters, and ring buffers for a clean server lifecycle. */
    public void reset() {
        Arrays.fill(ring, 0.0);
        Arrays.fill(scratchSort, 0.0);
        Arrays.fill(overloadRing, false);
        ringHead = 0;
        ringCount = 0;
        windowOverloadCount = 0;
        sampleCount = 0L;
        rejectedCount = 0L;
        spikeCount = 0L;
        consecutiveOverloadTicks = 0;
        consecutiveHealthyTicks = 0;
        lastTickMs = 0.0;
        ewmaMspt = 0.0;
        ewmaVariance = 0.0;
        minTickMs = 0.0;
        maxTickMs = 0.0;
        heapUsageRatio = 0.0;
        hasEwma = false;
        lastTickWasSpike = false;
        lastTickWasOverloaded = false;
    }

    /**
     * Computes p50/p95/p99 on demand by sorting the pre-allocated scratch copy.
     * Never called automatically during {@link #recordTick(double)}.
     */
    public PercentileSnapshot computePercentiles() {
        if (ringCount == 0) {
            return PercentileSnapshot.EMPTY;
        }
        sortScratch();
        double p50 = percentileFromSorted(0.50);
        double p95 = percentileFromSorted(0.95);
        double p99 = percentileFromSorted(0.99);
        return new PercentileSnapshot(p50, p95, p99, ringCount);
    }

    /** On-demand p50 approximation in milliseconds. */
    public double computeP50Ms() {
        if (ringCount == 0) return 0.0;
        sortScratch();
        return percentileFromSorted(0.50);
    }

    /** On-demand p95 approximation in milliseconds. */
    public double computeP95Ms() {
        if (ringCount == 0) return 0.0;
        sortScratch();
        return percentileFromSorted(0.95);
    }

    /** On-demand p99 approximation in milliseconds. */
    public double computeP99Ms() {
        if (ringCount == 0) return 0.0;
        sortScratch();
        return percentileFromSorted(0.99);
    }

    private void sortScratch() {
        if (ringCount == RING_CAPACITY) {
            System.arraycopy(ring, 0, scratchSort, 0, RING_CAPACITY);
        } else {
            System.arraycopy(ring, 0, scratchSort, 0, ringCount);
        }
        Arrays.sort(scratchSort, 0, ringCount);
    }

    private double percentileFromSorted(double quantile) {
        if (ringCount == 1) {
            return scratchSort[0];
        }
        double rank = quantile * (ringCount - 1);
        int lo = (int) Math.floor(rank);
        int hi = Math.min(ringCount - 1, lo + 1);
        double frac = rank - lo;
        return scratchSort[lo] + frac * (scratchSort[hi] - scratchSort[lo]);
    }

    private double spikeThresholdMs(double baselineEwma, boolean hasBaseline) {
        double budgetFloor = Math.max(VANILLA_TICK_BUDGET_MS, targetMspt * 1.25);
        if (!hasBaseline || baselineEwma <= 0.0) {
            return budgetFloor;
        }
        return Math.max(budgetFloor, baselineEwma * 1.75);
    }

    public boolean isSustainedOverload(int requiredConsecutiveTicks) {
        int threshold = Math.max(1, requiredConsecutiveTicks);
        return consecutiveOverloadTicks >= threshold;
    }

    public double windowOverloadRatio() {
        return ringCount == 0 ? 0.0 : (double) windowOverloadCount / (double) ringCount;
    }

    /** Estimates server TPS in [0.0, 20.0] based on rolling EWMA MSPT. */
    public double estimatedTps() {
        if (!hasEwma || ewmaMspt <= 0.0) {
            return 20.0;
        }
        return Math.min(20.0, 1000.0 / Math.max(VANILLA_TICK_BUDGET_MS, ewmaMspt));
    }

    public double stddevMspt() {
        return Math.sqrt(Math.max(0.0, ewmaVariance));
    }

    /** Approximate spread metric (2 * EWMA stddev) computed in O(1) without sorting. */
    public double spreadMspt() {
        return 2.0 * stddevMspt();
    }

    public void setTargetMspt(double targetMspt) {
        if (!Double.isFinite(targetMspt) || targetMspt <= 0.0) {
            throw new IllegalArgumentException("targetMspt must be finite and > 0");
        }
        this.targetMspt = targetMspt;
    }

    public void setEwmaAlpha(double ewmaAlpha) {
        if (!Double.isFinite(ewmaAlpha) || ewmaAlpha <= 0.0 || ewmaAlpha > 1.0) {
            throw new IllegalArgumentException("ewmaAlpha must be in (0, 1]");
        }
        this.ewmaAlpha = ewmaAlpha;
    }

    public void setHeapSampleStride(int heapSampleStride) {
        if (heapSampleStride < 1) {
            throw new IllegalArgumentException("heapSampleStride must be >= 1");
        }
        this.heapSampleStride = heapSampleStride;
    }

    public double getTargetMspt() { return targetMspt; }
    public double getEwmaAlpha() { return ewmaAlpha; }
    public int getHeapSampleStride() { return heapSampleStride; }
    public int getRingCount() { return ringCount; }
    public int getWindowOverloadCount() { return windowOverloadCount; }
    public long getSampleCount() { return sampleCount; }
    public long getRejectedCount() { return rejectedCount; }
    public long getSpikeCount() { return spikeCount; }
    public int getConsecutiveOverloadTicks() { return consecutiveOverloadTicks; }
    public int getConsecutiveHealthyTicks() { return consecutiveHealthyTicks; }
    public double getLastTickMs() { return lastTickMs; }
    public double getEwmaMspt() { return ewmaMspt; }
    public double getEwmaVariance() { return ewmaVariance; }
    public double getMinTickMs() { return minTickMs; }
    public double getMaxTickMs() { return maxTickMs; }
    public double getHeapUsageRatio() { return heapUsageRatio; }
    public boolean isLastTickWasSpike() { return lastTickWasSpike; }
    public boolean isLastTickWasOverloaded() { return lastTickWasOverloaded; }

    /** Estimated retained memory footprint in bytes (guaranteed &lt; 4 KiB). */
    public long estimatedMemoryBytes() {
        long ringBytes = 16L + (long) ring.length * 8L;
        long scratchBytes = 16L + (long) scratchSort.length * 8L;
        long overloadBytes = 16L + (long) overloadRing.length;
        long selfAndFields = 176L;
        return selfAndFields + ringBytes + scratchBytes + overloadBytes;
    }

    private static double readJvmHeapRatio() {
        Runtime rt = Runtime.getRuntime();
        long max = rt.maxMemory();
        long total = rt.totalMemory();
        long free = rt.freeMemory();
        long used = Math.max(0L, total - free);
        long denom = (max > 0L && max != Long.MAX_VALUE) ? max : total;
        if (denom <= 0L) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, (double) used / (double) denom));
    }
}
