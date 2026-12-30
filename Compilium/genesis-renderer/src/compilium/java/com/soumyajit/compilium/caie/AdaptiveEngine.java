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
    public record PolicyEvaluatedRecommendation(
            Recommendation recommendation,
            PolicyPrecedence.PolicyDecision policyDecision
    ) { }

    public static final double DEFAULT_ADVISORY_MIN_CONFIDENCE = AdaptiveAdvisory.DEFAULT_MIN_CONFIDENCE;
    public static final int DEFAULT_PRESSURE_CONFIRM_WINDOWS = 3;
    public static final int DEFAULT_RECOVERY_CONFIRM_WINDOWS = 4;
    public static final double PRESSURE_ENTER_RATIO = 1.10;
    public static final double PRESSURE_EXIT_RATIO = 0.95;

    private static final int MIN_FRAMES = 120, MIN_OUTCOMES = 8;
    private static final long COOLDOWN_NANOS = 30_000_000_000L;
    private static final double MIN_BENEFIT_MS = 0.5;
    private final Effect[][] effects = new Effect[Context.values().length][Action.values().length];
    private final FrameForecaster forecaster = new FrameForecaster();
    private final ActionOutcomeTracker outcomeTracker = new ActionOutcomeTracker();
    private long lastChange = Long.MIN_VALUE;
    private long lastClockNanos;
    private Action active = Action.NONE;
    private Context activeContext = Context.UNKNOWN;

    private AdaptiveAdvisory acceptedAdvisory = AdaptiveAdvisory.NONE;
    private String lastEvaluatedCategory = "unknown";
    private double lastEvaluatedConfidence = Double.NaN;
    private boolean lastEvaluatedFromAdvisory;
    private PolicyPrecedence.PolicyDecision lastPolicyDecision =
            PolicyPrecedence.PolicyDecision.allow(PolicyPrecedence.CAIE_DECISION);
    private String lastVetoReason = "";
    private String lastDecisionLabel = "HOLD";
    private boolean pressureWindowsObserved;
    private int consecutivePressureWindows;
    private int consecutiveRecoveryWindows;
    private boolean sustainedPressure;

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
        active = action; activeContext = context; lastChange = nowNanos; lastClockNanos = nowNanos;
        lastDecisionLabel = "APPLY:" + action.name();
        lastVetoReason = "";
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
        active = Action.NONE; activeContext = Context.UNKNOWN; lastChange = nowNanos; lastClockNanos = nowNanos;
        lastDecisionLabel = "HOLD";
    }

    /**
     * Accepts an external ML advisory (e.g., from CAML) strictly at tier 7
     * ({@link PolicyPrecedence#ML_RECOMMENDATION}). Invalid, warmup-incomplete, outlier,
     * or low-confidence advisories are rejected without altering active state.
     */
    public PolicyPrecedence.PolicyDecision acceptAdvisory(AdaptiveAdvisory advisory) {
        return acceptAdvisory(advisory, DEFAULT_ADVISORY_MIN_CONFIDENCE);
    }

    /**
     * Accepts an external ML advisory if usable at {@code minConfidence}.
     */
    public PolicyPrecedence.PolicyDecision acceptAdvisory(AdaptiveAdvisory advisory, double minConfidence) {
        PolicyPrecedence.PolicyDecision decision = PolicyPrecedence.evaluateAdvisory(advisory, minConfidence);
        lastPolicyDecision = decision;
        if (advisory != null) {
            lastEvaluatedCategory = advisory.workloadCategoryName();
            lastEvaluatedConfidence = Double.isFinite(advisory.confidence()) ? advisory.confidence() : Double.NaN;
            lastEvaluatedFromAdvisory = true;
        } else {
            lastEvaluatedCategory = "unknown";
            lastEvaluatedConfidence = Double.NaN;
            lastEvaluatedFromAdvisory = false;
        }
        if (decision.allowed()) {
            acceptedAdvisory = advisory;
            lastVetoReason = "";
        } else {
            acceptedAdvisory = AdaptiveAdvisory.NONE;
            lastVetoReason = decision.vetoReason();
        }
        return decision;
    }

    /** Clears any stored ML advisory and veto state. */
    public void clearAdvisory() {
        acceptedAdvisory = AdaptiveAdvisory.NONE;
        lastEvaluatedCategory = "unknown";
        lastEvaluatedConfidence = Double.NaN;
        lastEvaluatedFromAdvisory = false;
        lastVetoReason = "";
        lastPolicyDecision = PolicyPrecedence.PolicyDecision.allow(PolicyPrecedence.CAIE_DECISION);
    }

    public AdaptiveAdvisory acceptedAdvisory() { return acceptedAdvisory; }
    public boolean hasAcceptedAdvisory() { return acceptedAdvisory != AdaptiveAdvisory.NONE && acceptedAdvisory.valid(); }
    public PolicyPrecedence.PolicyDecision lastPolicyDecision() { return lastPolicyDecision; }
    public String lastVetoReason() { return lastVetoReason; }
    public ActionOutcomeTracker outcomeTracker() { return outcomeTracker; }

    /**
     * Feeds a completed window mean into the sustained-pressure hysteresis detector.
     * Requires {@value #DEFAULT_PRESSURE_CONFIRM_WINDOWS} consecutive high windows
     * ({@code > target * 1.10}) to assert pressure, and {@value #DEFAULT_RECOVERY_CONFIRM_WINDOWS}
     * consecutive calm windows ({@code < target * 0.95}) to clear it, discriminating
     * sustained pressure from transient spikes.
     */
    public boolean observePressureWindow(double windowMeanMs, double targetFrameMs) {
        if (!validWindow(windowMeanMs) || !validWindow(targetFrameMs)) {
            return sustainedPressure;
        }
        pressureWindowsObserved = true;
        double ratio = windowMeanMs / targetFrameMs;
        if (ratio > PRESSURE_ENTER_RATIO) {
            consecutivePressureWindows++;
            consecutiveRecoveryWindows = 0;
            if (consecutivePressureWindows >= DEFAULT_PRESSURE_CONFIRM_WINDOWS) {
                sustainedPressure = true;
            }
        } else if (ratio < PRESSURE_EXIT_RATIO) {
            consecutiveRecoveryWindows++;
            consecutivePressureWindows = 0;
            if (consecutiveRecoveryWindows >= DEFAULT_RECOVERY_CONFIRM_WINDOWS) {
                sustainedPressure = false;
            }
        } else {
            // Inside hysteresis deadband [0.95, 1.10]: decay streaks gently without toggling.
            consecutivePressureWindows = 0;
            consecutiveRecoveryWindows = 0;
        }
        return sustainedPressure;
    }

    public boolean isSustainedPressure() { return sustainedPressure; }
    public int consecutivePressureWindows() { return consecutivePressureWindows; }
    public int consecutiveRecoveryWindows() { return consecutiveRecoveryWindows; }

    public void resetPressureState() {
        pressureWindowsObserved = false;
        consecutivePressureWindows = 0;
        consecutiveRecoveryWindows = 0;
        sustainedPressure = false;
    }

    /**
     * Precedence-enforced recommendation path combining all 7 {@link PolicyPrecedence} tiers,
     * optional sustained-pressure confirmation, accepted ML advisory checks, and
     * {@link ActionOutcomeTracker} suspension cooldowns.
     */
    public PolicyEvaluatedRecommendation recommendWithPolicy(
            Context context,
            EnumSet<Action> allowed,
            double targetFrameMs,
            long nowNanos,
            PolicyPrecedence.PolicyRequest policy
    ) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(allowed);
        Objects.requireNonNull(policy);
        if (!validWindow(targetFrameMs)) {
            throw new IllegalArgumentException("Invalid target frame time");
        }
        lastClockNanos = nowNanos;

        // First enforce tiers 1..5 unconditionally (safety, compatibility, side, user config, restart-required).
        PolicyPrecedence.PolicyDecision decision = PolicyPrecedence.evaluate(
                policy.safetyAllowed(), policy.safetyVetoReason(),
                policy.compatibilityAllowed(), policy.compatibilityVetoReason(),
                policy.sideAllowed(), policy.sideVetoReason(),
                policy.userConfigAllowed(), policy.userConfigVetoReason(),
                policy.runtimeAdjustable(), policy.restartVetoReason(),
                policy.caieAllowed(), policy.caieVetoReason(),
                true, ""
        );
        if (decision.isVetoed()) {
            lastPolicyDecision = decision;
            lastVetoReason = decision.vetoReason();
            if (active != Action.NONE && decision.winner().overrides(PolicyPrecedence.CAIE_DECISION)) {
                lastDecisionLabel = "ROLLBACK:" + active.name();
                return new PolicyEvaluatedRecommendation(new Recommendation(Decision.ROLLBACK, active, 0), decision);
            }
            lastDecisionLabel = "HOLD";
            return new PolicyEvaluatedRecommendation(hold(), decision);
        }

        // Reject transient spikes when caller feeds pressure windows.
        if (active == Action.NONE && pressureWindowsObserved && !sustainedPressure) {
            PolicyPrecedence.PolicyDecision spikeVeto = PolicyPrecedence.PolicyDecision.veto(
                    PolicyPrecedence.CAIE_DECISION, "transient spike unconfirmed");
            lastPolicyDecision = spikeVeto;
            lastVetoReason = spikeVeto.vetoReason();
            lastDecisionLabel = "HOLD";
            return new PolicyEvaluatedRecommendation(hold(), spikeVeto);
        }

        // Filter out actions currently suspended by the closed-loop outcome tracker.
        EnumSet<Action> eligible = EnumSet.noneOf(Action.class);
        for (Action a : allowed) {
            if (a != Action.NONE && !outcomeTracker.isSuspended(a.ordinal(), nowNanos)) {
                eligible.add(a);
            }
        }
        if (active == Action.NONE && !allowed.isEmpty() && eligible.isEmpty()) {
            PolicyPrecedence.PolicyDecision suspVeto = PolicyPrecedence.PolicyDecision.veto(
                    PolicyPrecedence.CAIE_DECISION, "candidate actions suspended");
            lastPolicyDecision = suspVeto;
            lastVetoReason = suspVeto.vetoReason();
            lastDecisionLabel = "HOLD";
            return new PolicyEvaluatedRecommendation(hold(), suspVeto);
        }

        // Active action must be checked against original allowed set (never silently rolled back only because of new suspension).
        EnumSet<Action> recAllowed = active != Action.NONE ? allowed : eligible;
        Recommendation rec = recommend(context, recAllowed, targetFrameMs, nowNanos);
        if (rec.decision() == Decision.APPLY) {
            PolicyPrecedence.PolicyDecision allow = PolicyPrecedence.PolicyDecision.allow(
                    PolicyPrecedence.CAIE_DECISION,
                    hasAcceptedAdvisory() ? "ML advisory corroborated" : "empirical benefit verified");
            lastPolicyDecision = allow;
            lastVetoReason = "";
            lastDecisionLabel = "APPLY:" + rec.action().name();
            return new PolicyEvaluatedRecommendation(rec, allow);
        }
        if (rec.decision() == Decision.ROLLBACK) {
            PolicyPrecedence.PolicyDecision rb = PolicyPrecedence.PolicyDecision.allow(
                    PolicyPrecedence.CAIE_DECISION, "rollback required");
            lastPolicyDecision = rb;
            lastVetoReason = "";
            lastDecisionLabel = "ROLLBACK:" + rec.action().name();
            return new PolicyEvaluatedRecommendation(rec, rb);
        }

        // If CAIE chose HOLD, preserve any explicit ML veto reason when advisory was not recommended.
        if (!policy.mlRecommended()) {
            String reason = (policy.mlReason() == null || policy.mlReason().isBlank())
                    ? "no ML recommendation"
                    : policy.mlReason();
            PolicyPrecedence.PolicyDecision mlHold = PolicyPrecedence.PolicyDecision.veto(
                    PolicyPrecedence.ML_RECOMMENDATION, reason);
            lastPolicyDecision = mlHold;
            lastVetoReason = mlHold.vetoReason();
            lastDecisionLabel = "HOLD";
            return new PolicyEvaluatedRecommendation(rec, mlHold);
        }

        PolicyPrecedence.PolicyDecision holdDecision = PolicyPrecedence.PolicyDecision.allow(
                PolicyPrecedence.CAIE_DECISION, "holding");
        lastPolicyDecision = holdDecision;
        lastVetoReason = "";
        lastDecisionLabel = "HOLD";
        return new PolicyEvaluatedRecommendation(rec, holdDecision);
    }

    /** Returns a compact immutable diagnostic snapshot for Advanced HUD or logging. */
    public CaieDiagnosticState diagnosticState() {
        return diagnosticState(lastClockNanos);
    }

    /** Returns a compact immutable diagnostic snapshot evaluated at {@code nowNanos}. */
    public CaieDiagnosticState diagnosticState(long nowNanos) {
        String opState = active != Action.NONE ? "ACTIVE"
                : coolingDown(nowNanos) ? "COOLDOWN"
                : sustainedPressure ? "PRESSURE"
                : "OBSERVING";
        boolean hasAdv = hasAcceptedAdvisory();
        String category;
        double conf;
        if (hasAdv) {
            category = acceptedAdvisory.workloadCategoryName();
            conf = acceptedAdvisory.confidence();
        } else if (lastEvaluatedFromAdvisory && !lastVetoReason.isEmpty()) {
            // Keep label, confidence, and veto reason sourced from the same rejected advisory.
            category = lastEvaluatedCategory;
            conf = Double.isFinite(lastEvaluatedConfidence) ? lastEvaluatedConfidence : 0.0;
        } else {
            category = "unknown";
            conf = forecaster.confidence();
        }
        int suspendedCount = outcomeTracker.suspendedActionCount(nowNanos);
        return new CaieDiagnosticState(
                opState,
                category,
                conf,
                lastDecisionLabel,
                lastVetoReason,
                suspendedCount,
                outcomeTracker.lastVerdict().name(),
                hasAdv
        );
    }

    /** Clear observations on world, shader or workload transition; keep context-specific outcomes. */
    public void resetObservations() { forecaster.reset(); resetPressureState(); }
    public void notifyRegimeShift() { forecaster.notifyRegimeShift(); }
    public void resetLearning() {
        for (Effect[] row : effects) for (Effect effect : row) effect.clear();
        outcomeTracker.reset();
    }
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
