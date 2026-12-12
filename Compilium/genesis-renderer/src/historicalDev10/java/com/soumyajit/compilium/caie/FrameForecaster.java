package com.soumyajit.compilium.caie;

/**
 * Bounded prequential one-step forecasting. Each model is scored against the next
 * observation before it is updated; scores therefore never include future data.
 * Frame intervals are CPU-side intervals and are not measurements of GPU time.
 * Thread confined, with constant memory and work per observation.
 */
public final class FrameForecaster {
    public enum Model { PERSISTENCE, EXPONENTIAL, TREND, HOLT_DAMPED, NLMS }
    public record Forecast(double millis, Model model, int evaluated, double meanAbsoluteError) { }
    private static final double LEVEL_ALPHA = 0.12, TREND_ALPHA = 0.025, ERROR_ALPHA = 0.025;
    private static final double BOOSTED_ERROR_ALPHA = 0.10;
    private static final int REGIME_BOOST_SAMPLES = 16;
    private static final double DAMPING_PHI = 0.85;
    private static final double NLMS_MU = 0.15, NLMS_EPS = 1e-3;
    private static final double ENSEMBLE_EPS = 0.05;
    // 30 evaluations preserves warmup guard for 30-sample windows while adapting 2x faster than 60.
    private static final int WARMUP = 30;
    private static final Model[] MODELS = Model.values();
    private final double[] errors = new double[MODELS.length];
    private final double[] nlmsWeights = { 0.55, 0.25, 0.12, 0.08 };
    private final double[] nlmsHistory = new double[4];
    private double last, level, trend, holtLevel, holtTrend;
    private double ensembleError;
    private int observations, evaluated, regimeBoostRemaining;
    private Model selected = Model.EXPONENTIAL;

    /** Invalid intervals do not change models or evaluation state. */
    public boolean observe(double ms) {
        if (!Double.isFinite(ms) || ms <= 0 || ms > 10000) return false;
        if (observations == 0) {
            last = level = holtLevel = ms;
            java.util.Arrays.fill(nlmsHistory, ms);
            observations = 1;
            return true;
        }
        double alpha = regimeBoostRemaining > 0 ? BOOSTED_ERROR_ALPHA : ERROR_ALPHA;
        if (regimeBoostRemaining > 0) regimeBoostRemaining--;

        // Score ensemble and individual model forecasts from previous state before seeing this observation.
        double ensPred = ensembleForecast();
        double ensErr = Math.abs(ensPred - ms);
        ensembleError = evaluated == 0 ? ensErr : ensembleError + alpha * (ensErr - ensembleError);

        for (Model model : MODELS) {
            int i = model.ordinal();
            double error = Math.abs(predict(model) - ms);
            errors[i] = evaluated == 0 ? error : errors[i] + alpha * (error - errors[i]);
        }
        if (evaluated < Integer.MAX_VALUE) evaluated++;
        if (evaluated >= WARMUP) {
            Model best = selected;
            for (Model candidate : MODELS)
                if (errors[candidate.ordinal()] < errors[best.ordinal()] * 0.90) best = candidate;
            selected = best;
        }
        // Clamp the innovation only in the trend models. A single long pause must
        // not extrapolate a sustained trend; it still contributes fully to scoring.
        double delta = ms - level;
        double limit = Math.max(2.0, level * 0.5);
        double bounded = Math.max(-limit, Math.min(limit, delta));
        double oldLevel = level;
        level += LEVEL_ALPHA * bounded;
        trend += TREND_ALPHA * ((level - oldLevel) - trend);

        double prevHolt = holtLevel;
        holtLevel = 0.18 * (holtLevel + Math.max(-limit, Math.min(limit, ms - holtLevel))) + 0.82 * (holtLevel + DAMPING_PHI * holtTrend);
        holtTrend = 0.04 * (holtLevel - prevHolt) + (1.0 - 0.04) * DAMPING_PHI * holtTrend;

        // NLMS update with bounded normalized step.
        double predNlms = predictNlmsRaw();
        double normSq = NLMS_EPS;
        for (double h : nlmsHistory) normSq += h * h;
        double errNlms = Math.max(-limit, Math.min(limit, ms - predNlms));
        double step = (NLMS_MU * errNlms) / normSq;
        for (int i = 0; i < nlmsWeights.length; i++) {
            nlmsWeights[i] = Math.max(-2.0, Math.min(2.0, nlmsWeights[i] + step * nlmsHistory[i]));
        }
        System.arraycopy(nlmsHistory, 0, nlmsHistory, 1, nlmsHistory.length - 1);
        nlmsHistory[0] = ms;

        last = ms;
        if (observations < Integer.MAX_VALUE) observations++;
        return true;
    }

    private double predictNlmsRaw() {
        double sum = 0.0;
        for (int i = 0; i < nlmsWeights.length; i++) sum += nlmsWeights[i] * nlmsHistory[i];
        return sum;
    }

    private double predict(Model model) {
        double value = switch (model) {
            case PERSISTENCE -> last;
            case EXPONENTIAL -> level;
            case TREND -> level + trend;
            case HOLT_DAMPED -> holtLevel + DAMPING_PHI * holtTrend;
            case NLMS -> predictNlmsRaw();
        };
        return Math.max(0.01, Math.min(10000, value));
    }

    public Forecast forecast() {
        return observations == 0 ? new Forecast(Double.NaN, selected, 0, Double.NaN)
                : new Forecast(predict(selected), selected, evaluated, evaluated == 0 ? Double.NaN : errors[selected.ordinal()]);
    }

    public double modelMae(Model model) {
        return evaluated == 0 ? Double.NaN : errors[model.ordinal()];
    }

    /** Temporarily boosts error adaptation rate so model selection reacts faster to a new regime. */
    public void notifyRegimeShift() {
        regimeBoostRemaining = REGIME_BOOST_SAMPLES;
    }

    /** Forecast confidence in [0.0, 1.0] based on selected model MAE relative to baseline frame level. */
    public double confidence() {
        if (evaluated == 0 || !Double.isFinite(level) || level <= 0.0) {
            return 0.0;
        }
        double raw = 1.0 / (1.0 + errors[selected.ordinal()] / Math.max(1.0, level));
        return Math.max(0.0, Math.min(1.0, raw));
    }

    /** Bounded inverse-MAE weighted blend of top-performing models. */
    public double ensembleForecast() {
        if (observations == 0) {
            return Double.NaN;
        }
        if (evaluated == 0) {
            return predict(selected);
        }
        double minError = Double.POSITIVE_INFINITY;
        for (int i = 0; i < MODELS.length; i++) {
            if (errors[i] < minError) {
                minError = errors[i];
            }
        }
        double cutoff = minError * 2.5 + 0.1;
        double weightedSum = 0.0;
        double totalWeight = 0.0;
        for (Model model : MODELS) {
            double err = errors[model.ordinal()];
            if (err <= cutoff) {
                double w = 1.0 / (ENSEMBLE_EPS + err);
                weightedSum += w * predict(model);
                totalWeight += w;
            }
        }
        if (totalWeight <= 0.0) {
            return predict(selected);
        }
        return Math.max(0.01, Math.min(10000.0, weightedSum / totalWeight));
    }

    /** Returns true after warmup when the prequentially scored ensemble beats the single-best model. */
    public boolean isEnsembleBetter() {
        return evaluated >= WARMUP && Double.isFinite(ensembleError) && ensembleError < errors[selected.ordinal()];
    }

    public double ensembleMae() {
        return evaluated == 0 ? Double.NaN : ensembleError;
    }

    public int observations() { return observations; }

    public void reset() {
        java.util.Arrays.fill(errors, 0);
        nlmsWeights[0] = 0.55; nlmsWeights[1] = 0.25; nlmsWeights[2] = 0.12; nlmsWeights[3] = 0.08;
        java.util.Arrays.fill(nlmsHistory, 0);
        last = level = trend = holtLevel = holtTrend = 0;
        ensembleError = 0;
        observations = evaluated = regimeBoostRemaining = 0;
        selected = Model.EXPONENTIAL;
    }
}
