package com.soumyajit.compilium.client;

import com.soumyajit.compilium.compatibility.ModCompatibility.OculusState;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.config.PerformanceProfile;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

/** Owns the render-thread runtime, including on frames without a usable presentation interval. */
final class CaieLifecycle {
    static final long WARMUP_NANOS = 15_000_000_000L;
    static final long LONG_INTERRUPTION_NANOS = 60_000_000_000L;

    record Settings(int targetFps, PerformanceProfile profile, boolean diagnosticThrottling,
                    Map<String, Object> policy) {
        Settings {
            if (targetFps <= 0) targetFps = CompiliumConfigSnapshot.defaults().targetFps();
        }

        static Settings from(CompiliumConfigSnapshot snapshot) {
            Map<String, Object> policy = new HashMap<>();
            snapshot.asMap().forEach((key, value) -> {
                if (key.startsWith("adaptive.") || key.startsWith("protected.") || key.startsWith("rendering.")
                        || key.startsWith("optimization.") || key.startsWith("culling.")
                        || key.endsWith("ParticlesEnabled")
                        || key.equals("extras.entityShadowsEnabled") || key.equals("extras.textureAnimationsEnabled")
                        || key.equals("extras.cloudDistanceChunks") || key.equals("extras.particleDistanceCap")) {
                    policy.put(key, value);
                }
            });
            int target = snapshot.targetFps();
            return new Settings(target, PerformanceProfile.fromNameOrTarget(snapshot.performanceProfile(), target),
                    snapshot.allowDiagnosticThrottling(), Map.copyOf(policy));
        }
    }

    record Context(Object world, Object dimension, OculusState shaders, int pipelineGeneration, Settings settings,
                   boolean enabled, boolean rendered, boolean paused, boolean playerPresent,
                   boolean guiOpen, boolean overlayOpen, boolean focused, boolean frameCapLimited) {
        boolean available() {
            return rendered && !paused && playerPresent && !guiOpen && !overlayOpen && focused && !frameCapLimited;
        }

        boolean matches(Context prior) {
            return world == prior.world && Objects.equals(dimension, prior.dimension)
                    && shaders == prior.shaders && pipelineGeneration == prior.pipelineGeneration
                    && settings.equals(prior.settings);
        }
    }

    private final LongSupplier clock;
    private final Function<Settings, DiagnosticAdaptiveRuntime> create;
    private final Consumer<DiagnosticAdaptiveRuntime> retire;
    private DiagnosticAdaptiveRuntime runtime;
    private Context owner;
    private long warmupStart;
    private long warmupDuration;
    private boolean suspended;
    private long suspendedAt;

    CaieLifecycle(LongSupplier clock, Function<Settings, DiagnosticAdaptiveRuntime> create,
                  Consumer<DiagnosticAdaptiveRuntime> retire) {
        this.clock = clock;
        this.create = create;
        this.retire = retire;
    }

    void present(Context context, double intervalMs, boolean readyToCreate) {
        long now = clock.getAsLong();
        if (!context.enabled || context.world == null || (runtime != null && !context.matches(owner))) {
            if (!dispose(now, "context ended") || !context.enabled || context.world == null) return;
        } else if (runtime != null && runtime.requiresRecovery()) {
            // Keep ownership until every failed reversal succeeds. Wait for a fresh warm-up after recovery.
            if (!runtime.retryRollback(now)) return;
            restartWarmup(now);
            suspended = false;
            if (!context.available()) suspend(now);
            return;
        }

        if (!context.available()) {
            if (runtime != null && !suspended) {
                suspend(now);
                runtime.invalidate(now, "observation suspended", false);
            }
            return;
        }
        if (runtime == null) {
            if (!readyToCreate) return;
            runtime = create.apply(context.settings);
            runtime.startContext(context.shaders);
            owner = context;
            restartWarmup(now);
            return;
        }
        if (suspended) {
            suspended = false;
            if (now - suspendedAt >= LONG_INTERRUPTION_NANOS) {
                runtime.invalidate(now, "long interruption", true);
                restartWarmup(now);
            } else {
                warmupStart = now;
            }
            // The first presentation interval can span the interruption.
            return;
        }
        if (Double.isFinite(intervalMs) && intervalMs >= LONG_INTERRUPTION_NANOS / 1_000_000.0) {
            runtime.invalidate(now, "presentation interrupted", true);
            restartWarmup(now);
            return;
        }
        if (warmupRemaining(now) == 0) {
            runtime.observe(intervalMs, now, context.settings.diagnosticThrottling, context.shaders);
        }
    }

    void rendererReloaded() {
        if (runtime == null) return;
        long now = clock.getAsLong();
        runtime.invalidate(now, "renderer reload", true);
        restartWarmup(now);
        // Reload can run while the presentation loop is stopped.
        suspended = true;
        suspendedAt = now;
    }

    void checkShaderContext(OculusState shaders, int pipelineGeneration) {
        if (runtime != null && (shaders != owner.shaders || pipelineGeneration != owner.pipelineGeneration)) {
            dispose(clock.getAsLong(), "shader pipeline changed");
        }
    }

    void shutdown() {
        dispose(clock.getAsLong(), "runtime shutdown");
    }

    /** Learning reset retains the owner if rollback needs a later retry. */
    void resetLearning() {
        if (runtime == null) return;
        runtime.resetLearning();
        rendererReloaded();
    }

    DiagnosticAdaptiveRuntime runtime() {
        return runtime;
    }

    long warmupRemainingSeconds(long now) {
        return runtime == null ? 0 : (warmupRemaining(now) + 999_999_999L) / 1_000_000_000L;
    }

    private long warmupRemaining(long now) {
        return suspended ? warmupDuration : Math.max(0L, warmupDuration - Math.max(0L, now - warmupStart));
    }

    private void suspend(long now) {
        warmupDuration = warmupRemaining(now);
        suspended = true;
        suspendedAt = now;
    }

    private void restartWarmup(long now) {
        warmupStart = now;
        warmupDuration = WARMUP_NANOS;
    }

    private boolean dispose(long now, String reason) {
        if (runtime == null) return true;
        if (runtime.requiresRecovery()) {
            if (!runtime.retryRollback(now)) return false;
        } else {
            runtime.invalidate(now, reason, true);
            if (runtime.requiresRecovery()) return false;
        }
        DiagnosticAdaptiveRuntime retired = runtime;
        runtime = null;
        owner = null;
        suspended = false;
        retire.accept(retired);
        return true;
    }
}
