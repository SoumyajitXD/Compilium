package com.soumyajit.compilium.caie;

/** Conservative classifier: no CPU/GPU inference is possible from frame intervals alone. */
public final class WorkloadClassifier {
    public enum Kind {
        UNKNOWN,
        MEMORY,
        GARBAGE_COLLECTION,
        HIGH_PARTICLE_ACTIVITY,
        HIGH_ENTITY_COUNT,
        FRAME_TIME_SHIFT,
        SHADERS_WITH_SLOW_FRAMES,
        CPU_PRESSURE_SUSPECTED,
        GPU_PRESSURE_SUSPECTED,
        CHUNK_COMPILATION_PRESSURE,
        FRAME_CAP_LIMITED,
        LOADING_OR_TRANSITION,
        MIXED
    }

    public record RichSignals(
            boolean sufficient,
            double meanMs,
            double targetMs,
            double stutterRate,
            double gpuMs,
            boolean gpuFresh,
            boolean frameCapLimited,
            boolean loadingOrTransition,
            int chunkQueueDepth,
            double particleRate,
            double entityLoad,
            double heapFraction,
            long gcDelta,
            boolean shadersActive,
            RegimeDetector.Status regime
    ) { }

    public record Result(Kind kind, double confidence, String explanation) { }
    private WorkloadClassifier() { }

    /** Heap occupancy is directly measured; collection count change is measured, not a pause duration. */
    public static Result classify(WorkloadTelemetry.Snapshot frames, long heapUsed, long heapMax, long gcCollections) {
        if (frames == null || !frames.sufficient()) return new Result(Kind.UNKNOWN, 0, "insufficient valid frame intervals");
        boolean memory = heapMax > 0 && heapUsed >= 0 && heapUsed <= heapMax && (double) heapUsed / heapMax >= .90;
        // A collection coinciding with stutters is suggestive, not proof of causality.
        boolean gc = gcCollections > 0 && frames.stutterFraction() >= .02;
        if (memory && gc) return new Result(Kind.MIXED, .45, "high heap occupancy and collections with stutters; attribution uncertain");
        if (memory) return new Result(Kind.MEMORY, .45, "high heap occupancy; allocation pressure unmeasured");
        if (gc) return new Result(Kind.GARBAGE_COLLECTION, .35, "collections and stutters coincide; pause time unmeasured");
        return new Result(Kind.UNKNOWN, 0, "CPU and GPU timing unavailable");
    }

    /** Classifies workload from extracted runtime features and regime status without guessing CPU vs GPU. */
    public static Result classify(FeaturePipeline.Features features, RegimeDetector.Status regime) {
        if (features == null || !features.sufficient()) {
            return new Result(Kind.UNKNOWN, 0.0, "insufficient valid feature samples");
        }
        return classifySignals(
                features.heapFraction(),
                features.gcDelta(),
                features.stutterRate(),
                features.particleRate(),
                features.entityLoad(),
                features.shadersActive(),
                features.meanMs(),
                regime
        );
    }

    /** Overload for allocation-free {@link FeaturePipeline.MutableFeatures} view. */
    public static Result classify(FeaturePipeline.MutableFeatures features, RegimeDetector.Status regime) {
        if (features == null || !features.sufficient()) {
            return new Result(Kind.UNKNOWN, 0.0, "insufficient valid feature samples");
        }
        return classifySignals(
                features.heapFraction(),
                features.gcDelta(),
                features.stutterRate(),
                features.particleRate(),
                features.entityLoad(),
                features.shadersActive(),
                features.meanMs(),
                regime
        );
    }

    /**
     * Conservative bottleneck classifier using multi-signal evidence, freshness, and confidence thresholds.
     * Never subtracts GPU elapsed time from frame time to estimate CPU time, never equates GPU elapsed
     * time with GPU utilization %, and never infers system-wide RAM pressure from JVM heap alone.
     */
    public static Result classify(RichSignals s) {
        if (s == null) {
            return new Result(Kind.UNKNOWN, 0.0, "no signals");
        }
        if (s.loadingOrTransition()) {
            return new Result(Kind.LOADING_OR_TRANSITION, 0.85, "loading or world-transition activity");
        }
        if (s.frameCapLimited()) {
            return new Result(Kind.FRAME_CAP_LIMITED, 0.90, "VSync or framerate cap active");
        }
        if (!s.sufficient() || !Double.isFinite(s.meanMs()) || s.meanMs() <= 0.0) {
            return new Result(Kind.UNKNOWN, 0.0, "insufficient valid feature samples");
        }

        double target = (Double.isFinite(s.targetMs()) && s.targetMs() > 0.0) ? s.targetMs() : 16.667;
        boolean memory = Double.isFinite(s.heapFraction()) && s.heapFraction() >= 0.88;
        boolean gc = s.gcDelta() > 0 && Double.isFinite(s.stutterRate()) && s.stutterRate() >= 0.02;
        if (memory && gc) {
            return new Result(Kind.MIXED, 0.60, "high JVM heap (>= 88%) and GC collections with stutters; system RAM unmeasured");
        }
        if (memory) {
            return new Result(Kind.MEMORY, 0.55, "high JVM heap occupancy (>= 88%); system RAM unmeasured");
        }
        if (gc) {
            return new Result(Kind.GARBAGE_COLLECTION, 0.50, "GC collections coincide with stutters; pause duration unmeasured");
        }

        boolean gpuValid = s.gpuFresh() && Double.isFinite(s.gpuMs()) && s.gpuMs() > 0.0;
        boolean gpuPressure = gpuValid && s.gpuMs() >= target * 0.80 && s.meanMs() >= target * 0.95;
        boolean cpuPressure = gpuValid && s.meanMs() > target * 1.10 && s.gpuMs() < target * 0.55;
        boolean chunkPressure = s.chunkQueueDepth() >= 16 || (s.chunkQueueDepth() >= 8 && s.meanMs() > target * 1.05);
        boolean particles = Double.isFinite(s.particleRate()) && s.particleRate() >= 120.0;
        boolean entities = Double.isFinite(s.entityLoad()) && s.entityLoad() >= 300.0;
        boolean shaders = s.shadersActive() && s.meanMs() > target * 1.10;
        boolean shift = s.regime() != null && s.regime().shiftDetected();

        int domainSignals = (gpuPressure ? 1 : 0) + (cpuPressure ? 1 : 0) + (chunkPressure ? 1 : 0)
                + (particles ? 1 : 0) + (entities ? 1 : 0);
        if (domainSignals >= 2 && !gpuPressure && !cpuPressure) {
            return new Result(Kind.MIXED, 0.60, "concurrent workload pressures (" + domainSignals + " domains)");
        }
        if (gpuPressure) {
            double gpuRatio = s.gpuMs() / target;
            double frameRatio = s.meanMs() / target;
            double severity = Math.max(0.0, (gpuRatio - 0.80) * 0.30)
                    + Math.max(0.0, (frameRatio - 0.95) * 0.15);
            double confidence = Math.max(0.50, Math.min(0.95, 0.50 + severity));
            return new Result(Kind.GPU_PRESSURE_SUSPECTED, confidence,
                    "GL timer elapsed near/above frame budget; GPU utilization unmeasured");
        }
        if (cpuPressure) {
            return new Result(Kind.CPU_PRESSURE_SUSPECTED, 0.30,
                    "low GL time, CPU or external waits unresolved");
        }
        if (chunkPressure) {
            return new Result(Kind.CHUNK_COMPILATION_PRESSURE, 0.70,
                    "elevated chunk rebuild queue depth (>=" + s.chunkQueueDepth() + ")");
        }
        if (particles) {
            return new Result(Kind.HIGH_PARTICLE_ACTIVITY, 0.65, "elevated particle rate (>= 120/s)");
        }
        if (entities) {
            return new Result(Kind.HIGH_ENTITY_COUNT, 0.65, "elevated entity count (>= 300)");
        }
        if (shaders) {
            return new Result(Kind.SHADERS_WITH_SLOW_FRAMES, 0.60, "shaders active above target budget");
        }
        if (shift) {
            return new Result(Kind.FRAME_TIME_SHIFT, 0.50, "sustained frame-time regime shift; cause unknown");
        }
        return new Result(Kind.UNKNOWN, 0.0, gpuValid
                ? "no dominant bottleneck identified"
                : "no dominant workload bottleneck; GPU timing unavailable");
    }

    private static Result classifySignals(
            double heapFraction,
            long gcDelta,
            double stutterRate,
            double particleRate,
            double entityLoad,
            boolean shadersActive,
            double meanMs,
            RegimeDetector.Status regime
    ) {
        boolean memory = Double.isFinite(heapFraction) && heapFraction >= 0.88;
        boolean gc = gcDelta > 0 && Double.isFinite(stutterRate) && stutterRate >= 0.02;
        if (memory && gc) {
            return new Result(Kind.MIXED, 0.55, "high heap occupancy (>= 88%) and collections coincide with stutters; cause unknown");
        }
        if (memory) {
            return new Result(Kind.MEMORY, 0.55, "high heap occupancy (>= 88%); allocation pressure unmeasured");
        }
        if (gc) {
            return new Result(Kind.GARBAGE_COLLECTION, 0.45, "GC collections and stutters coincide; pause time unmeasured");
        }

        boolean particles = Double.isFinite(particleRate) && particleRate >= 120.0;
        boolean entities = Double.isFinite(entityLoad) && entityLoad >= 300.0;
        boolean shaders = shadersActive && Double.isFinite(meanMs) && meanMs > 18.0;
        boolean chunkShift = regime != null && regime.shiftDetected();

        int activeSignals = (particles ? 1 : 0) + (entities ? 1 : 0) + (shaders ? 1 : 0) + (chunkShift ? 1 : 0);
        if (activeSignals >= 2) {
            return new Result(Kind.MIXED, 0.55, buildMixedExplanation(particles, entities, shaders, chunkShift));
        }
        if (particles) {
            return new Result(Kind.HIGH_PARTICLE_ACTIVITY, 0.65, "elevated particle rate (>= 120/s); bottleneck unverified");
        }
        if (entities) {
            return new Result(Kind.HIGH_ENTITY_COUNT, 0.65, "elevated entity count (>= 300); bottleneck unverified");
        }
        if (shaders) {
            return new Result(Kind.SHADERS_WITH_SLOW_FRAMES, 0.60, "shaders active above target budget; cause unknown");
        }
        if (chunkShift) {
            return new Result(Kind.FRAME_TIME_SHIFT, 0.50, "sustained frame-time regime shift; cause unknown");
        }
        return new Result(Kind.UNKNOWN, 0.0, "no dominant workload bottleneck; CPU and GPU timing unavailable");
    }

    private static String buildMixedExplanation(boolean particles, boolean entities, boolean shaders, boolean chunkShift) {
        StringBuilder sb = new StringBuilder("concurrent signals (cause unknown):");
        if (particles) sb.append(" particles>=120/s");
        if (entities) sb.append(" entities>=300");
        if (shaders) sb.append(" shaders+mean>18ms");
        if (chunkShift) sb.append(" regime_shift");
        return sb.toString();
    }
}
