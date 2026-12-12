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
        MIXED
    }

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
        boolean entities = Double.isFinite(entityLoad) && entityLoad >= 80.0;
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
            return new Result(Kind.HIGH_ENTITY_COUNT, 0.65, "elevated entity count (>= 80); bottleneck unverified");
        }
        if (shaders) {
            return new Result(Kind.SHADERS_WITH_SLOW_FRAMES, 0.60, "shaders active with elevated frame time (> 18ms); cause unknown");
        }
        if (chunkShift) {
            return new Result(Kind.FRAME_TIME_SHIFT, 0.50, "sustained frame-time regime shift; cause unknown");
        }
        return new Result(Kind.UNKNOWN, 0.0, "no dominant workload bottleneck; CPU and GPU timing unavailable");
    }

    private static String buildMixedExplanation(boolean particles, boolean entities, boolean shaders, boolean chunkShift) {
        StringBuilder sb = new StringBuilder("concurrent signals (cause unknown):");
        if (particles) sb.append(" particles>=120/s");
        if (entities) sb.append(" entities>=80");
        if (shaders) sb.append(" shaders+mean>18ms");
        if (chunkShift) sb.append(" regime_shift");
        return sb.toString();
    }
}
