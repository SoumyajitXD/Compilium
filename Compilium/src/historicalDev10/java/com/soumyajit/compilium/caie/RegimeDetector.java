package com.soumyajit.compilium.caie;

/**
 * Robust workload regime-change detector using adaptive baseline EMA,
 * MAD-normalized deviation, and two-sided CUSUM accumulation.
 * Distinguishes transient single-frame spikes from sustained workload shifts.
 */
public final class RegimeDetector {
    public enum Regime {
        STABLE,
        PRESSURE_RISING,
        REGIME_SHIFT,
        RECOVERING
    }

    public record Status(Regime regime, boolean shiftDetected, double zScore, double cusumPos, double cusumNeg) { }

    private double baselineMs;
    private double devMs = 1.0;
    private double cusumPos;
    private double cusumNeg;
    private int samples;
    private Regime current = Regime.STABLE;

    public Status observe(double windowMeanMs, double windowMadMs) {
        if (!Double.isFinite(windowMeanMs) || windowMeanMs <= 0.0) {
            return new Status(current, false, 0.0, cusumPos, cusumNeg);
        }
        if (samples == 0) {
            baselineMs = windowMeanMs;
            devMs = Math.max(0.5, Double.isFinite(windowMadMs) ? windowMadMs : 1.0);
            samples = 1;
            return new Status(Regime.STABLE, false, 0.0, 0.0, 0.0);
        }

        double scale = Math.max(0.75, devMs);
        double z = (windowMeanMs - baselineMs) / scale;
        // Clamp single-window outlier contribution to prevent one GC pause from corrupting CUSUM.
        double clampedZ = Math.max(-3.2, Math.min(3.2, z));

        double slack = 0.45;
        double threshold = 3.0;
        cusumPos = Math.max(0.0, cusumPos + clampedZ - slack);
        cusumNeg = Math.max(0.0, cusumNeg - clampedZ - slack);

        boolean shift = false;
        if (cusumPos > threshold) {
            current = Regime.REGIME_SHIFT;
            shift = true;
            baselineMs = windowMeanMs;
            cusumPos = 0.0;
            cusumNeg = 0.0;
        } else if (cusumNeg > threshold) {
            current = Regime.RECOVERING;
            shift = true;
            baselineMs = windowMeanMs;
            cusumPos = 0.0;
            cusumNeg = 0.0;
        } else if (cusumPos > 1.5) {
            current = Regime.PRESSURE_RISING;
        } else {
            current = Regime.STABLE;
            baselineMs += 0.12 * (windowMeanMs - baselineMs);
        }

        if (Double.isFinite(windowMadMs) && windowMadMs >= 0.0) {
            devMs += 0.15 * (Math.max(0.5, windowMadMs) - devMs);
        }
        samples++;
        return new Status(current, shift, z, cusumPos, cusumNeg);
    }

    public Regime regime() { return current; }

    public double baselineMs() { return baselineMs; }

    public double devMs() { return devMs; }

    /** Clears accumulated CUSUM drift while preserving the learned baseline and deviation. */
    public void resetDrift() {
        cusumPos = 0.0;
        cusumNeg = 0.0;
        current = Regime.STABLE;
    }

    public void reset() {
        baselineMs = 0.0;
        devMs = 1.0;
        cusumPos = 0.0;
        cusumNeg = 0.0;
        samples = 0;
        current = Regime.STABLE;
    }
}
