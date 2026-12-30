package com.soumyajit.compilium.server;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Isolated server-side intelligent diagnostics engine.
 * <p>
 * Completely separated from the client CAIE engine and rendering frame times.
 * Consumes {@link ServerTickObserver} plus optional {@link ServerAdvisory} predictions
 * (wired externally without compile coupling to ML implementation classes).
 * <p>
 * Read-only diagnostics only: never alters vanilla gameplay rules, mob spawning,
 * entity AI, chunk ticking, or random tick behavior.
 */
public final class ServerCaieEngine {
    public static final double DEFAULT_TARGET_MSPT = 40.0;
    public static final int DEFAULT_SUSTAINED_OVERLOAD_TICKS = 60;
    public static final int DEFAULT_LOG_COOLDOWN_SECONDS = 60;
    public static final double DEFAULT_MEMORY_PRESSURE_RATIO = 0.85;
    public static final double CRITICAL_MEMORY_PRESSURE_RATIO = 0.92;
    public static final int DEFAULT_RECOVERY_TICKS = 40;
    public static final int DEFAULT_WARMUP_TICKS = 20;
    public static final double DEFAULT_MIN_ADVISORY_CONFIDENCE = 0.65;
    public static final double SUSTAINED_WINDOW_OVERLOAD_RATIO = 0.60;
    public static final int SUSTAINED_WINDOW_MIN_SAMPLES = 40;
    public static final int SPIKE_HOLD_TICKS = 10;

    /** Bounded immutable diagnostic snapshot emitted on demand or on state transitions. */
    public record DiagnosticSnapshot(
            ServerWorkloadState state,
            long tickCount,
            double lastTickMs,
            double ewmaMspt,
            double p50Mspt,
            double p95Mspt,
            double p99Mspt,
            double estimatedTps,
            double heapUsageRatio,
            int overloadDurationTicks,
            long spikeCount,
            boolean advisoryAvailable,
            double advisoryConfidence,
            double advisoryPredictedMspt,
            String advisoryCategory,
            String recommendation
    ) { }

    private final ServerTickObserver observer;
    private final ServerAdvisory.Mutable reusableAdvisory = new ServerAdvisory.Mutable();

    private boolean diagnosticsEnabled = true;
    private boolean adaptiveLearningEnabled = true;
    private double targetMspt = DEFAULT_TARGET_MSPT;
    private int sustainedOverloadTicks = DEFAULT_SUSTAINED_OVERLOAD_TICKS;
    private long logCooldownNanos = TimeUnit.SECONDS.toNanos(DEFAULT_LOG_COOLDOWN_SECONDS);
    private double memoryPressureRatio = DEFAULT_MEMORY_PRESSURE_RATIO;
    private int recoveryTicks = DEFAULT_RECOVERY_TICKS;
    private int warmupTicks = DEFAULT_WARMUP_TICKS;
    private double minAdvisoryConfidence = DEFAULT_MIN_ADVISORY_CONFIDENCE;

    private volatile ServerAdvisory.AdvisoryUpdater advisoryUpdater;
    private volatile Runnable resetCallback;

    private ServerWorkloadState state = ServerWorkloadState.STOPPED;
    private ServerWorkloadState lastLoggedState = ServerWorkloadState.STOPPED;
    private boolean running;
    private long lastLogNanos;
    private boolean hasLogged;
    private int ticksSinceLastSpike = Integer.MAX_VALUE;
    private int transitionCooldownRemaining;

    public ServerCaieEngine() {
        this(new ServerTickObserver(DEFAULT_TARGET_MSPT));
    }

    public ServerCaieEngine(ServerTickObserver observer) {
        this.observer = Objects.requireNonNull(observer, "observer");
    }

    /** Configures engine parameters safely with clamping. */
    public synchronized void configure(
            boolean diagnosticsEnabled,
            boolean adaptiveLearningEnabled,
            double targetMspt,
            int sustainedOverloadTicks,
            int logCooldownSeconds,
            double memoryPressureRatio,
            int recoveryTicks,
            int warmupTicks
    ) {
        this.diagnosticsEnabled = diagnosticsEnabled;
        this.adaptiveLearningEnabled = adaptiveLearningEnabled;
        this.targetMspt = clampDouble(targetMspt, 10.0, 50.0, DEFAULT_TARGET_MSPT);
        this.sustainedOverloadTicks = clampInt(sustainedOverloadTicks, 10, 1200, DEFAULT_SUSTAINED_OVERLOAD_TICKS);
        int clampedCooldown = clampInt(logCooldownSeconds, 5, 3600, DEFAULT_LOG_COOLDOWN_SECONDS);
        this.logCooldownNanos = TimeUnit.SECONDS.toNanos(clampedCooldown);
        this.memoryPressureRatio = clampDouble(memoryPressureRatio, 0.50, 0.98, DEFAULT_MEMORY_PRESSURE_RATIO);
        this.recoveryTicks = clampInt(recoveryTicks, 10, 600, DEFAULT_RECOVERY_TICKS);
        this.warmupTicks = clampInt(warmupTicks, 1, 400, DEFAULT_WARMUP_TICKS);
        this.observer.setTargetMspt(this.targetMspt);
    }

    /** Attaches or clears the optional ML advisory updater (e.g. backed by {@code ServerCamlPredictor}). */
    public void setAdvisoryUpdater(ServerAdvisory.AdvisoryUpdater updater) {
        this.advisoryUpdater = updater;
        if (updater == null) {
            synchronized (this) {
                reusableAdvisory.reset();
            }
        }
    }

    /** Registers a callback invoked on {@link #start()}, {@link #stop()}, and {@link #reset()} to reset external predictors. */
    public void setResetCallback(Runnable resetCallback) {
        this.resetCallback = resetCallback;
    }

    /** Initializes a clean diagnostic session for a starting server. */
    public synchronized void start() {
        resetInternal();
        running = true;
        state = diagnosticsEnabled ? ServerWorkloadState.WARMING_UP : ServerWorkloadState.STABLE;
    }

    /** Stops the engine and clears rolling session state cleanly. */
    public synchronized void stop() {
        running = false;
        resetInternal();
        state = ServerWorkloadState.STOPPED;
    }

    /** Resets rolling telemetry and advisory state without changing {@link #isRunning()}. */
    public synchronized void reset() {
        boolean wasRunning = running;
        resetInternal();
        state = wasRunning
                ? (diagnosticsEnabled ? ServerWorkloadState.WARMING_UP : ServerWorkloadState.STABLE)
                : ServerWorkloadState.STOPPED;
    }

    private void resetInternal() {
        observer.reset();
        reusableAdvisory.reset();
        lastLoggedState = ServerWorkloadState.STOPPED;
        lastLogNanos = 0L;
        hasLogged = false;
        ticksSinceLastSpike = Integer.MAX_VALUE;
        transitionCooldownRemaining = 0;
        Runnable cb = this.resetCallback;
        if (cb != null) {
            cb.run();
        }
    }

    /**
     * Hot-path tick entrypoint when using an attached {@link ServerAdvisory.AdvisoryUpdater}.
     * Zero allocations in steady state.
     */
    public synchronized ServerWorkloadState onTick(double tickMs) {
        return onTickInternal(tickMs, null, 0.0, 0.0);
    }

    /**
     * Hot-path tick entrypoint accepting optional normalized entity/chunk pressure signals
     * forwarded to an attached {@link ServerAdvisory.AdvisoryUpdater}.
     */
    public synchronized ServerWorkloadState onTick(double tickMs, double entityPressure, double chunkPressure) {
        return onTickInternal(tickMs, null, sanitize01(entityPressure), sanitize01(chunkPressure));
    }

    /**
     * Hot-path tick entrypoint accepting an explicit {@link ServerAdvisory} snapshot.
     * Bypasses any attached {@link ServerAdvisory.AdvisoryUpdater} for this tick.
     */
    public synchronized ServerWorkloadState onTick(double tickMs, ServerAdvisory explicitAdvisory) {
        return onTickInternal(tickMs, explicitAdvisory == null ? ServerAdvisory.NONE : explicitAdvisory, 0.0, 0.0);
    }

    private ServerWorkloadState onTickInternal(
            double tickMs,
            ServerAdvisory explicitAdvisory,
            double entityPressure,
            double chunkPressure
    ) {
        if (!running || !diagnosticsEnabled) {
            return state;
        }
        if (!observer.recordTick(tickMs)) {
            return state;
        }

        if (observer.isLastTickWasSpike()) {
            ticksSinceLastSpike = 0;
        } else if (ticksSinceLastSpike < Integer.MAX_VALUE) {
            ticksSinceLastSpike++;
        }

        if (transitionCooldownRemaining > 0) {
            transitionCooldownRemaining--;
        }

        // Resolve advisory only when adaptive learning is enabled
        if (!adaptiveLearningEnabled) {
            reusableAdvisory.reset();
        } else if (explicitAdvisory != null) {
            reusableAdvisory.copyFrom(explicitAdvisory);
        } else {
            ServerAdvisory.AdvisoryUpdater updater = this.advisoryUpdater;
            if (updater != null) {
                boolean updated = updater.update(
                        tickMs,
                        observer.getEwmaMspt(),
                        observer.spreadMspt(),
                        entityPressure,
                        chunkPressure,
                        observer.getHeapUsageRatio(),
                        reusableAdvisory
                );
                if (!updated) {
                    reusableAdvisory.reset();
                }
            } else {
                reusableAdvisory.reset();
            }
        }

        ServerWorkloadState nextState = classifyState();
        if (nextState != state) {
            state = nextState;
            if (nextState == ServerWorkloadState.SUSTAINED_PRESSURE
                    || nextState == ServerWorkloadState.CRITICAL_OVERLOAD
                    || nextState == ServerWorkloadState.MEMORY_PRESSURE) {
                transitionCooldownRemaining = Math.max(10, recoveryTicks / 2);
            }
        }
        return state;
    }

    private ServerWorkloadState classifyState() {
        long samples = observer.getSampleCount();
        double ewma = observer.getEwmaMspt();
        double heap = observer.getHeapUsageRatio();
        int consecutiveOverload = observer.getConsecutiveOverloadTicks();
        int consecutiveHealthy = observer.getConsecutiveHealthyTicks();
        int requiredWindowSamples = Math.min(
                ServerTickObserver.RING_CAPACITY,
                Math.max(SUSTAINED_WINDOW_MIN_SAMPLES, sustainedOverloadTicks)
        );
        boolean windowOverloaded = observer.getRingCount() >= requiredWindowSamples
                && observer.windowOverloadRatio() >= SUSTAINED_WINDOW_OVERLOAD_RATIO;

        boolean advisoryActionable = adaptiveLearningEnabled && reusableAdvisory.isActionable(minAdvisoryConfidence);
        boolean advisoryMemoryPressure = advisoryActionable
                && "MEMORY_PRESSURE".equalsIgnoreCase(reusableAdvisory.getCategoryName());
        boolean advisorySustained = advisoryActionable && reusableAdvisory.isSustainedOverload();
        boolean advisorySpike = advisoryActionable && reusableAdvisory.isTransientSpike();

        double criticalMspt = Math.max(ServerTickObserver.VANILLA_TICK_BUDGET_MS, targetMspt * 1.25);
        double severeMspt = Math.max(75.0, criticalMspt * 1.35);

        if (samples < warmupTicks) {
            return ServerWorkloadState.WARMING_UP;
        }

        // High-confidence memory pressure takes precedence once past warmup (or immediately at critical heap)
        if (heap >= CRITICAL_MEMORY_PRESSURE_RATIO
                || heap >= memoryPressureRatio
                || advisoryMemoryPressure) {
            return ServerWorkloadState.MEMORY_PRESSURE;
        }

        boolean sustainedWindowWithStreak = windowOverloaded
                && consecutiveOverload >= Math.max(10, sustainedOverloadTicks / 4);
        boolean critical = (ewma >= criticalMspt && (consecutiveOverload >= sustainedOverloadTicks || sustainedWindowWithStreak))
                || (ewma >= severeMspt && consecutiveOverload >= sustainedOverloadTicks);
        if (critical) {
            return ServerWorkloadState.CRITICAL_OVERLOAD;
        }

        int minAdvisoryOverloadStreak = Math.max(5, sustainedOverloadTicks / 6);
        boolean sustained = consecutiveOverload >= sustainedOverloadTicks
                || (sustainedWindowWithStreak && ewma >= targetMspt * 0.90)
                || (advisorySustained
                    && samples >= warmupTicks + Math.max(5, sustainedOverloadTicks / 4)
                    && ewma >= targetMspt * 0.85
                    && (state == ServerWorkloadState.SUSTAINED_PRESSURE
                        || state == ServerWorkloadState.CRITICAL_OVERLOAD
                        || consecutiveOverload >= minAdvisoryOverloadStreak));
        if (sustained) {
            return ServerWorkloadState.SUSTAINED_PRESSURE;
        }

        // Hysteresis: hold elevated state until enough consecutive healthy ticks elapse
        if (state.isOverloaded()) {
            boolean heapRecovered = heap < (memoryPressureRatio - 0.05);
            boolean tickRecovered = consecutiveHealthy >= recoveryTicks && ewma < (targetMspt * 0.92);
            if (!tickRecovered || !heapRecovered || transitionCooldownRemaining > 0) {
                return state;
            }
        }

        boolean recentSpike = ticksSinceLastSpike < SPIKE_HOLD_TICKS || (advisorySpike && observer.isLastTickWasOverloaded());
        if (recentSpike) {
            return ServerWorkloadState.TRANSIENT_SPIKE;
        }

        return ServerWorkloadState.STABLE;
    }

    /** Generates an immutable diagnostic snapshot on demand (computes percentiles outside the hot path). */
    public synchronized DiagnosticSnapshot snapshot() {
        ServerTickObserver.PercentileSnapshot pct = observer.computePercentiles();
        boolean advAvailable = adaptiveLearningEnabled && reusableAdvisory.isAvailable();
        double advConf = advAvailable ? reusableAdvisory.getConfidence() : 0.0;
        double advPred = advAvailable ? reusableAdvisory.getPredictedMspt() : 0.0;
        String advCat = advAvailable ? reusableAdvisory.getCategoryName() : "UNKNOWN";
        double heap = observer.getHeapUsageRatio();
        double ewma = observer.getEwmaMspt();
        double tps = observer.estimatedTps();

        return new DiagnosticSnapshot(
                state,
                observer.getSampleCount(),
                observer.getLastTickMs(),
                ewma,
                pct.p50Ms(),
                pct.p95Ms(),
                pct.p99Ms(),
                tps,
                heap,
                observer.getConsecutiveOverloadTicks(),
                observer.getSpikeCount(),
                advAvailable,
                advConf,
                advPred,
                advCat,
                buildRecommendation(state, ewma, heap, advAvailable, advCat)
        );
    }

    /**
     * Checks whether a diagnostic message may be emitted right now without violating cooldown.
     * Never spams logs during sustained overload or transient spikes.
     */
    public synchronized boolean shouldLogNow(long nowNanos) {
        if (!running || !diagnosticsEnabled) {
            return false;
        }
        // Never emit periodic spam for healthy steady state or warmup
        if (state == ServerWorkloadState.STOPPED
                || state == ServerWorkloadState.WARMING_UP
                || state == ServerWorkloadState.STABLE) {
            // Allow one recovery notice only when transitioning back from an overloaded state
            if (state == ServerWorkloadState.STABLE && lastLoggedState.isOverloaded()) {
                return !hasLogged || (nowNanos - lastLogNanos) >= logCooldownNanos;
            }
            return false;
        }
        if (state == ServerWorkloadState.TRANSIENT_SPIKE && !lastLoggedState.isOverloaded()) {
            // Keep transient spikes rate-limited and quiet until cooldown elapses
            return !hasLogged || (nowNanos - lastLogNanos) >= logCooldownNanos;
        }
        return !hasLogged || (nowNanos - lastLogNanos) >= logCooldownNanos;
    }

    /** Emits a rate-limited diagnostic summary via {@code sink} when permitted by cooldown. */
    public synchronized boolean maybeLogDiagnostic(long nowNanos, Consumer<String> sink) {
        if (sink == null || !shouldLogNow(nowNanos)) {
            return false;
        }
        DiagnosticSnapshot snap = snapshot();
        hasLogged = true;
        lastLogNanos = nowNanos;
        lastLoggedState = snap.state();
        sink.accept(formatDiagnosticLog(snap));
        return true;
    }

    public static String formatDiagnosticLog(DiagnosticSnapshot snap) {
        String base = String.format(
                Locale.ROOT,
                "[Compilium Server] state=%s ewma=%.1fms p95=%.1fms tps=%.1f heap=%.0f%% overloadTicks=%d spikes=%d",
                snap.state(),
                snap.ewmaMspt(),
                snap.p95Mspt(),
                snap.estimatedTps(),
                snap.heapUsageRatio() * 100.0,
                snap.overloadDurationTicks(),
                snap.spikeCount()
        );
        if (snap.advisoryAvailable()) {
            base += String.format(
                    Locale.ROOT,
                    " ml=%s(pred=%.1fms,conf=%.2f)",
                    snap.advisoryCategory(),
                    snap.advisoryPredictedMspt(),
                    snap.advisoryConfidence()
            );
        }
        return base + " | " + snap.recommendation();
    }

    private static String buildRecommendation(
            ServerWorkloadState state,
            double ewmaMspt,
            double heapRatio,
            boolean advisoryAvailable,
            String advisoryCategory
    ) {
        return switch (state) {
            case STOPPED -> "Server diagnostics stopped.";
            case WARMING_UP -> "Collecting initial server tick baseline.";
            case STABLE -> "Server tick cadence is healthy.";
            case TRANSIENT_SPIKE -> "Brief tick spike observed (likely chunk generation, save, or GC); monitor before tuning.";
            case MEMORY_PRESSURE -> String.format(
                    Locale.ROOT,
                    "Heap utilization elevated (%.0f%%); inspect memory-heavy mods, chunk caches, or JVM GC settings.",
                    heapRatio * 100.0
            );
            case SUSTAINED_PRESSURE -> {
                if (advisoryAvailable && "ENTITY_HEAVY".equalsIgnoreCase(advisoryCategory)) {
                    yield "Sustained tick pressure with high entity signal; audit mob farms, dropped items, and loaded entity counts.";
                }
                yield String.format(
                        Locale.ROOT,
                        "Sustained tick pressure (%.1f ms EWMA); review view/simulation distance, active chunk loaders, and tick-heavy entities.",
                        ewmaMspt
                );
            }
            case CRITICAL_OVERLOAD -> String.format(
                    Locale.ROOT,
                    "Critical server overload (%.1f ms EWMA); profile tick time (e.g. spark), audit loaded chunks/entities, and check heap pressure.",
                    ewmaMspt
            );
        };
    }

    private static double clampDouble(double value, double min, double max, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static int clampInt(int value, int min, int max, int fallback) {
        if (value < min) return min;
        return Math.min(value, max);
    }

    private static double sanitize01(double value) {
        if (!Double.isFinite(value) || value < 0.0) return 0.0;
        return Math.min(1.0, value);
    }

    public ServerTickObserver observer() { return observer; }
    public synchronized ServerWorkloadState getState() { return state; }
    public synchronized boolean isRunning() { return running; }
    public synchronized boolean isDiagnosticsEnabled() { return diagnosticsEnabled; }
    public synchronized boolean isAdaptiveLearningEnabled() { return adaptiveLearningEnabled; }
    public synchronized double getTargetMspt() { return targetMspt; }
    public synchronized int getSustainedOverloadTicks() { return sustainedOverloadTicks; }
    public synchronized long getLogCooldownNanos() { return logCooldownNanos; }
    public synchronized double getMemoryPressureRatio() { return memoryPressureRatio; }
    public synchronized int getRecoveryTicks() { return recoveryTicks; }
    public synchronized int getWarmupTicks() { return warmupTicks; }
    public synchronized double getMinAdvisoryConfidence() { return minAdvisoryConfidence; }

    public synchronized void setMinAdvisoryConfidence(double minAdvisoryConfidence) {
        this.minAdvisoryConfidence = clampDouble(minAdvisoryConfidence, 0.0, 1.0, DEFAULT_MIN_ADVISORY_CONFIDENCE);
    }
}
