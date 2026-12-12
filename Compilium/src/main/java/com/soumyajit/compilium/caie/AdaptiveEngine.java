package com.soumyajit.compilium.caie;

import java.util.EnumSet;
import java.util.Objects;

/**
 * Experimental, thread-confined learning core. It never changes game settings.
 * Callers must measure comparable, settled windows and apply recommendations only
 * through independently verified reversible actions. All times are milliseconds.
 */
public final class AdaptiveEngine {
    public enum Context { UNKNOWN, CPU, GPU, MIXED }
    public enum Action { NONE, REDUCE_COSMETIC_PARTICLES, REDUCE_ENTITY_DISTANCE }
    public enum Decision { HOLD, APPLY, ROLLBACK }
    public record Recommendation(Decision decision, Action action, double conservativeBenefitMs) { }

    private static final int MIN_FRAMES = 120, MIN_OUTCOMES = 8;
    private static final long COOLDOWN_NANOS = 30_000_000_000L;
    private static final double ALPHA = 0.05, MIN_BENEFIT_MS = 0.5;
    private final Effect[][] effects = new Effect[Context.values().length][Action.values().length];
    private final FrameForecaster forecaster = new FrameForecaster();
    private long lastChange = Long.MIN_VALUE;
    private Action active = Action.NONE;
    private Context activeContext = Context.UNKNOWN;

    public AdaptiveEngine() {
        for (int c = 0; c < effects.length; c++)
            for (int a = 0; a < effects[c].length; a++) effects[c][a] = new Effect();
    }

    /** Returns false for missing or implausible observations; no state is changed. */
    public boolean observeFrame(double millis) { return forecaster.observe(millis); }

    /** Prequentially selected, bounded one-step forecast; empty observation returns NaN. */
    public double predictedFrameMs() { return forecaster.forecast().millis(); }
    public FrameForecaster.Forecast forecastDetails() { return forecaster.forecast(); }
    public double forecastConfidence() { return forecaster.confidence(); }
    public int observationCount() { return forecaster.observations(); }

    /**
     * Supplies a paired, comparable measured outcome: positive means the action
     * reduced frame time. Only record after accounting for confounders; this
     * class cannot establish causality or validate an external measurement.
     */
    public void recordOutcome(Context context, Action action, double beforeMs, double afterMs) {
        Objects.requireNonNull(context); Objects.requireNonNull(action);
        if (context == Context.UNKNOWN || action == Action.NONE || !validWindow(beforeMs) || !validWindow(afterMs))
            throw new IllegalArgumentException("Outcome requires known context, action and valid window means");
        effects[context.ordinal()][action.ordinal()].add(beforeMs - afterMs);
    }

    /**
     * Counterfactual-aware outcome estimation blending measured {@code beforeMs} with
     * {@link FrameForecaster}'s predicted untreated frame time weighted by forecast confidence.
     */
    public void recordOutcome(
            Context context,
            Action action,
            double beforeMs,
            double afterMs,
            double predictedUntreatedMs,
            double forecastConfidence
    ) {
        Objects.requireNonNull(context); Objects.requireNonNull(action);
        if (context == Context.UNKNOWN || action == Action.NONE || !validWindow(beforeMs) || !validWindow(afterMs))
            throw new IllegalArgumentException("Outcome requires known context, action and valid window means");
        double effectiveBefore = counterfactualBaseline(beforeMs, predictedUntreatedMs, forecastConfidence);
        effects[context.ordinal()][action.ordinal()].add(effectiveBefore - afterMs);
    }

    public static double counterfactualBaseline(double beforeMs, double predictedUntreatedMs, double forecastConfidence) {
        if (!Double.isFinite(predictedUntreatedMs) || predictedUntreatedMs <= 0.0 || predictedUntreatedMs > 10_000.0) {
            return beforeMs;
        }
        double conf = Double.isFinite(forecastConfidence) ? Math.max(0.0, Math.min(1.0, forecastConfidence)) : 0.0;
        double weight = 0.35 * conf;
        return (1.0 - weight) * beforeMs + weight * predictedUntreatedMs;
    }

    /**
     * Recommends only actions explicitly permitted by the caller, with enough
     * measured outcomes and a conservative lower confidence bound. No exploration
     * is performed. Active actions are held until explicitly rolled back.
     */
    public Recommendation recommend(Context context, EnumSet<Action> allowed, double targetFrameMs, long nowNanos) {
        Objects.requireNonNull(context); Objects.requireNonNull(allowed);
        if (!validWindow(targetFrameMs)) throw new IllegalArgumentException("Invalid target frame time");
        if (active != Action.NONE && (!allowed.contains(active) || context != activeContext))
            return new Recommendation(Decision.ROLLBACK, active, 0);
        if (active != Action.NONE || forecaster.observations() < MIN_FRAMES || context == Context.UNKNOWN ||
                predictedFrameMs() <= targetFrameMs * 1.10 || coolingDown(nowNanos)) return hold();
        Action best = Action.NONE; double benefit = MIN_BENEFIT_MS;
        for (Action action : allowed) {
            if (action == Action.NONE) continue;
            Effect effect = effects[context.ordinal()][action.ordinal()];
            double lower = effect.lowerBound();
            if (effect.count >= MIN_OUTCOMES && lower > benefit) { best = action; benefit = lower; }
        }
        return best == Action.NONE ? hold() : new Recommendation(Decision.APPLY, best, benefit);
    }

    /** State changes must follow successful external application, never a recommendation alone. */
    public void applied(Action action, Context context, long nowNanos) {
        if (active != Action.NONE || action == null || action == Action.NONE || context == null || context == Context.UNKNOWN || coolingDown(nowNanos))
            throw new IllegalStateException("Unsafe action transition");
        active = action; activeContext = context; lastChange = nowNanos;
    }

    /** Explicit safety evaluation bypasses cooldown when a measured regression occurs. */
    public Recommendation checkRegression(double beforeMs, double afterMs) {
        if (!validWindow(beforeMs) || !validWindow(afterMs)) throw new IllegalArgumentException("Invalid window");
        if (active != Action.NONE && afterMs > beforeMs * 1.10 && afterMs - beforeMs > 1.0)
            return new Recommendation(Decision.ROLLBACK, active, 0);
        return hold();
    }

    public void rolledBack(long nowNanos) {
        if (active == Action.NONE) throw new IllegalStateException("No active action");
        active = Action.NONE; activeContext = Context.UNKNOWN; lastChange = nowNanos;
    }

    /** Clear observations on world, shader or workload transition; keep context-specific outcomes. */
    public void resetObservations() { forecaster.reset(); }
    public void notifyRegimeShift() { forecaster.notifyRegimeShift(); }
    public void resetLearning() { for (Effect[] row : effects) for (Effect effect : row) effect.clear(); }
    public Action activeAction() { return active; }
    private boolean coolingDown(long now) { return lastChange != Long.MIN_VALUE && (now < lastChange || now - lastChange < COOLDOWN_NANOS); }
    private static boolean validWindow(double value) { return Double.isFinite(value) && value > 0 && value <= 10_000; }
    private static Recommendation hold() { return new Recommendation(Decision.HOLD, Action.NONE, 0); }

    private static final class Effect {
        int count; double mean, m2;
        void add(double value) {
            // Bound lifetime weighting and numerical growth while retaining an adaptive estimate.
            if (count >= 1024) { count = 512; m2 *= 0.5; }
            count++; double delta = value - mean; mean += delta / count; m2 += delta * (value - mean);
        }
        double lowerBound() { return count < 2 ? Double.NEGATIVE_INFINITY : mean - 2.0 * Math.sqrt((m2 / (count - 1)) / count); }
        void clear() { count = 0; mean = m2 = 0; }
    }
}
