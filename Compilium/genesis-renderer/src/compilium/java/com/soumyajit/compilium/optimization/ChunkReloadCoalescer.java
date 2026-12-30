package com.soumyajit.compilium.optimization;

/**
 * Pure-Java coalescing guard that prevents redundant chunk-builder worker restarts
 * when multiple reload notifications fire in rapid succession for the same world
 * and effective render distance (e.g., during dimension transitions).
 */
public final class ChunkReloadCoalescer {
    public static final long DEFAULT_COALESCE_NANOS = 250_000_000L;
    public static final long DEFAULT_VIEW_DISTANCE_COALESCE_NANOS = 1_500_000_000L;

    private ChunkReloadCoalescer() { }

    public static boolean shouldSkipRedundantReload(
            boolean hasManager,
            boolean sameWorld,
            boolean sameRenderDistance,
            long elapsedSinceLastInitNanos
    ) {
        return shouldSkipRedundantReload(hasManager, sameWorld, sameRenderDistance, false, elapsedSinceLastInitNanos);
    }

    /**
     * Shader-safe reload coalescing guard. Any change in shader state or Oculus pipeline
     * epoch ALWAYS bypasses coalescing so legitimate shader reloads never get swallowed.
     */
    public static boolean shouldSkipRedundantReload(
            boolean hasManager,
            boolean sameWorld,
            boolean sameRenderDistance,
            boolean shaderStateChanged,
            long elapsedSinceLastInitNanos
    ) {
        return hasManager
                && sameWorld
                && sameRenderDistance
                && !shaderStateChanged
                && elapsedSinceLastInitNanos >= 0L
                && elapsedSinceLastInitNanos < DEFAULT_COALESCE_NANOS;
    }

    /**
     * Wider coalescing guard for delayed reload notifications (such as Oculus dimension
     * pipeline recreation or server view-distance sync packets) when the active
     * RenderSectionManager already matches the current world and effective render distance.
     */
    public static boolean shouldSkipRedundantViewDistanceReload(
            boolean hasManager,
            boolean sameWorld,
            boolean sameRenderDistance,
            long elapsedSinceLastInitNanos
    ) {
        return shouldSkipRedundantViewDistanceReload(hasManager, sameWorld, sameRenderDistance, false, elapsedSinceLastInitNanos);
    }

    public static boolean shouldSkipRedundantViewDistanceReload(
            boolean hasManager,
            boolean sameWorld,
            boolean sameRenderDistance,
            boolean shaderStateChanged,
            long elapsedSinceLastInitNanos
    ) {
        return hasManager
                && sameWorld
                && sameRenderDistance
                && !shaderStateChanged
                && elapsedSinceLastInitNanos >= 0L
                && elapsedSinceLastInitNanos < DEFAULT_VIEW_DISTANCE_COALESCE_NANOS;
    }

    /** Convenience epoch-aware check used by {@code SodiumWorldRenderer.reload()}. */
    public static boolean shouldSkipReload(
            boolean hasManager,
            boolean sameWorld,
            boolean sameRenderDistance,
            int currentShaderEpoch,
            int lastInitShaderEpoch,
            long elapsedSinceLastInitNanos
    ) {
        boolean shaderStateChanged = currentShaderEpoch != lastInitShaderEpoch;
        return shouldSkipRedundantReload(hasManager, sameWorld, sameRenderDistance, shaderStateChanged, elapsedSinceLastInitNanos)
                || shouldSkipRedundantViewDistanceReload(hasManager, sameWorld, sameRenderDistance, shaderStateChanged, elapsedSinceLastInitNanos);
    }

    /**
     * Dimension-transition-aware reload coalescing guard.
     * <p>
     * Suppresses the single redundant Oculus pipeline-version epoch bump emitted immediately after
     * {@code SodiumWorldRenderer.loadWorld()} creates the new dimension's {@code RenderSectionManager},
     * provided neither the Oculus enabled state nor the active shaderpack changed.
     * Any shader toggle, pack switch, Zepholume profile change, or explicit shader reload keybind
     * (after the single pending dimension bump is consumed or outside the window) ALWAYS bypasses coalescing.
     */
    public static boolean shouldSkipReloadWithDimensionGuard(
            boolean hasManager,
            boolean sameWorld,
            boolean sameRenderDistance,
            boolean oculusStateChanged,
            boolean shaderPackChanged,
            int currentShaderEpoch,
            int lastInitShaderEpoch,
            boolean pendingDimensionPipelineReload,
            long elapsedSinceLastInitNanos
    ) {
        if (!hasManager || !sameWorld || !sameRenderDistance) {
            return false;
        }
        if (oculusStateChanged || shaderPackChanged) {
            return false;
        }
        if (elapsedSinceLastInitNanos < 0L || elapsedSinceLastInitNanos >= DEFAULT_VIEW_DISTANCE_COALESCE_NANOS) {
            return false;
        }
        boolean shaderEpochChanged = currentShaderEpoch != lastInitShaderEpoch;
        if (shaderEpochChanged) {
            return pendingDimensionPipelineReload;
        }
        return true;
    }
}
