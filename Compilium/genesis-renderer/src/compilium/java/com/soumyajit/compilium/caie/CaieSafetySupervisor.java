package com.soumyajit.compilium.caie;

/**
 * Runtime safety supervisor for CAIE 3.0.
 * Monitors invalid telemetry, sustained CAIE overhead, repeated rollback failures,
 * action oscillation, and invalid model state. Trips into an inactive fallback state
 * when any safety invariant is violated.
 */
public final class CaieSafetySupervisor {
    public static final double DEFAULT_MAX_OVERHEAD_MICROS = 500.0;
    public static final int DEFAULT_SUSTAINED_OVERHEAD_TICKS = 10;
    public static final int DEFAULT_MAX_INVALID_TELEMETRY = 5;
    public static final int DEFAULT_MAX_ROLLBACK_FAILURES = 2;
    public static final int DEFAULT_MAX_OSCILLATIONS = 4;
    public static final long DEFAULT_OSCILLATION_WINDOW_NANOS = 30_000_000_000L;

    private final double maxOverheadMicros;
    private final int sustainedOverheadTicks;
    private final int maxInvalidTelemetry;
    private final int maxRollbackFailures;
    private final int maxOscillations;
    private final long oscillationWindowNanos;

    private final long[] transitionTimesNanos;
    private int transitionHead;
    private int transitionCount;

    private int consecutiveInvalidTelemetry;
    private int consecutiveOverheadTicks;
    private int consecutiveRollbackFailures;
    private boolean tripped;
    private long oscillationAt;
    private boolean oscillation;

    public boolean recoverOscillation(long now, boolean cleanAndReversed) {
        if (!tripped || !oscillation || !cleanAndReversed || now < oscillationAt || now - oscillationAt < 60_000_000_000L)
            return false;
        reset();
        return true;
    }
    private String lastSafetyTripReason = "none";

    public CaieSafetySupervisor() {
        this(
                DEFAULT_MAX_OVERHEAD_MICROS,
                DEFAULT_SUSTAINED_OVERHEAD_TICKS,
                DEFAULT_MAX_INVALID_TELEMETRY,
                DEFAULT_MAX_ROLLBACK_FAILURES,
                DEFAULT_MAX_OSCILLATIONS,
                DEFAULT_OSCILLATION_WINDOW_NANOS
        );
    }

    public CaieSafetySupervisor(
            double maxOverheadMicros,
            int sustainedOverheadTicks,
            int maxInvalidTelemetry,
            int maxRollbackFailures,
            int maxOscillations,
            long oscillationWindowNanos
    ) {
        if (!Double.isFinite(maxOverheadMicros) || maxOverheadMicros <= 0.0
                || sustainedOverheadTicks < 1
                || maxInvalidTelemetry < 1
                || maxRollbackFailures < 1
                || maxOscillations < 2
                || oscillationWindowNanos <= 0L) {
            throw new IllegalArgumentException("invalid safety supervisor thresholds");
        }
        this.maxOverheadMicros = maxOverheadMicros;
        this.sustainedOverheadTicks = sustainedOverheadTicks;
        this.maxInvalidTelemetry = maxInvalidTelemetry;
        this.maxRollbackFailures = maxRollbackFailures;
        this.maxOscillations = maxOscillations;
        this.oscillationWindowNanos = oscillationWindowNanos;
        this.transitionTimesNanos = new long[Math.max(8, maxOscillations * 2)];
    }

    public boolean isTripped() {
        return tripped;
    }

    public boolean isSafeToOperate() {
        return !tripped;
    }

    public String lastSafetyTripReason() {
        return lastSafetyTripReason;
    }

    /**
     * Checks frame-time telemetry validity. Trips after sustained non-finite or non-positive values.
     */
    public boolean observeTelemetry(double frameMs) {
        if (tripped) {
            return false;
        }
        if (!Double.isFinite(frameMs) || frameMs <= 0.0 || frameMs > 10_000.0) {
            consecutiveInvalidTelemetry++;
            if (consecutiveInvalidTelemetry >= maxInvalidTelemetry) {
                trip("invalid telemetry (non-finite or out-of-range frameMs)");
            }
        } else {
            consecutiveInvalidTelemetry = 0;
        }
        return !tripped;
    }

    /**
     * Checks per-tick CAIE CPU overhead in microseconds. Trips if {@code > maxOverheadMicros} sustained.
     */
    public boolean observeOverhead(double tickMicros) {
        if (tripped) {
            return false;
        }
        if (!Double.isFinite(tickMicros) || tickMicros < 0.0) {
            consecutiveOverheadTicks++;
            if (consecutiveOverheadTicks >= sustainedOverheadTicks) {
                trip("invalid CAIE overhead measurement");
            }
            return !tripped;
        }
        if (tickMicros > maxOverheadMicros) {
            consecutiveOverheadTicks++;
            if (consecutiveOverheadTicks >= sustainedOverheadTicks) {
                trip("excessive CAIE overhead (> " + (int) Math.round(maxOverheadMicros) + " us/tick sustained)");
            }
        } else {
            consecutiveOverheadTicks = 0;
        }
        return !tripped;
    }

    /**
     * Tracks rollback outcomes. Trips if rollbacks fail repeatedly.
     */
    public boolean observeRollbackResult(boolean success) {
        if (tripped) {
            return false;
        }
        if (!success) {
            consecutiveRollbackFailures++;
            if (consecutiveRollbackFailures >= maxRollbackFailures) {
                trip("repeated rollback failures");
            }
        } else {
            consecutiveRollbackFailures = 0;
        }
        return !tripped;
    }

    /**
     * Records an action apply/rollback transition timestamp and trips on rapid oscillation.
     */
    public boolean observeActionTransition(long nowNanos) {
        if (tripped) {
            return false;
        }
        transitionTimesNanos[transitionHead] = nowNanos;
        transitionHead = (transitionHead + 1) % transitionTimesNanos.length;
        if (transitionCount < transitionTimesNanos.length) {
            transitionCount++;
        }
        int recent = 0;
        for (int i = 0; i < transitionCount; i++) {
            long ts = transitionTimesNanos[i];
            if (nowNanos >= ts && nowNanos - ts <= oscillationWindowNanos) {
                recent++;
            }
        }
        if (recent >= maxOscillations) {
            trip("action oscillation (rapid apply/rollback cycles)");
            oscillationAt = nowNanos;
            oscillation = true;
        }
        return !tripped;
    }

    /**
     * Verifies model state validity (e.g., finite estimates/weights). Trips immediately on invalid state.
     */
    public boolean observeModelState(boolean valid) {
        if (tripped) {
            return false;
        }
        if (!valid) {
            trip("invalid model state");
        }
        return !tripped;
    }

    public void trip(String reason) {
        oscillation = false;
        this.tripped = true;
        this.lastSafetyTripReason = (reason == null || reason.isBlank()) ? "safety trip" : reason;
    }

    public void reset() {
        oscillation = false;
        tripped = false;
        lastSafetyTripReason = "none";
        consecutiveInvalidTelemetry = 0;
        consecutiveOverheadTicks = 0;
        consecutiveRollbackFailures = 0;
        transitionHead = 0;
        transitionCount = 0;
    }
}
