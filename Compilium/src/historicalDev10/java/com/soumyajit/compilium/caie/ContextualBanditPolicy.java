package com.soumyajit.compilium.caie;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Contextual online bandit policy for action selection.
 * Combines discounted empirical context-bucket estimates with discounted Ridge LinUCB
 * over {@value FeaturePipeline#FEATURE_COUNT} normalized runtime features using
 * allocation-free Sherman-Morrison rank-1 updates.
 */
public final class ContextualBanditPolicy {
    public record ActionScore(
            String actionId,
            double expectedBenefitMs,
            double uncertaintyBonus,
            double qualityPenalty,
            double netUtility,
            int observations
    ) { }

    public record ActionCandidate(
            String id,
            double qualityCost,
            double switchingCost,
            boolean permitted
    ) { }

    private static final int DIM = FeaturePipeline.FEATURE_COUNT;
    private static final double LAMBDA = 1.0;
    private static final double GAMMA = 0.96;
    private static final double DIAG_FLOOR = 1e-4;
    private static final double DIAG_CEIL = 10.0;
    private static final double MAX_THETA_NORM = 25.0;

    private static final double DEFAULT_QUALITY_WEIGHT = 1.25;
    private static final double DEFAULT_EXPLORATION_WEIGHT = 0.25;

    private final Map<String, Map<String, AdaptiveController.Estimate>> byContextEstimates = new LinkedHashMap<>();
    private final Map<String, Map<String, DiscountedStat>> byContextDiscounted = new LinkedHashMap<>();
    private final Map<String, LinModel> linModels = new LinkedHashMap<>();
    private final double[] scratchAx = new double[DIM];
    private final double[] scratchX = new double[DIM];
    private int totalTrials;

    public void recordOutcome(String context, String actionId, double benefitMs) {
        recordOutcome(context, actionId, benefitMs, null);
    }

    /**
     * Records an observed outcome for {@code (context, actionId)} and optionally updates
     * the per-action discounted LinUCB model with the normalized context feature vector.
     */
    public void recordOutcome(String context, String actionId, double reward, double[] features) {
        if (context == null || actionId == null || !Double.isFinite(reward)) {
            return;
        }
        Map<String, AdaptiveController.Estimate> ctxEst =
                byContextEstimates.computeIfAbsent(context, k -> new LinkedHashMap<>());
        ctxEst.compute(actionId, (k, old) -> old == null
                ? new AdaptiveController.Estimate(1, reward, 0.0)
                : old.add(reward));

        Map<String, DiscountedStat> ctxDisc =
                byContextDiscounted.computeIfAbsent(context, k -> new LinkedHashMap<>());
        DiscountedStat stat = ctxDisc.get(actionId);
        if (stat == null) {
            stat = new DiscountedStat();
            ctxDisc.put(actionId, stat);
        }
        stat.add(reward);
        totalTrials++;

        if (validFeatures(features)) {
            for (int i = 0; i < DIM; i++) {
                scratchX[i] = clamp01(features[i]);
            }
            LinModel model = linModels.computeIfAbsent(actionId, k -> new LinModel());
            model.update(scratchX, reward, scratchAx);
        }
    }

    public ActionScore score(
            String context,
            ActionCandidate candidate,
            double explorationWeight,
            double maxQualityCost,
            boolean allowExploration
    ) {
        return score(context, candidate, explorationWeight, maxQualityCost, allowExploration, DEFAULT_QUALITY_WEIGHT);
    }

    public ActionScore score(
            String context,
            ActionCandidate candidate,
            double explorationWeight,
            double maxQualityCost,
            boolean allowExploration,
            double qualityWeight
    ) {
        Objects.requireNonNull(candidate);
        if (!candidate.permitted() || candidate.qualityCost() > maxQualityCost) {
            return new ActionScore(candidate.id(), Double.NEGATIVE_INFINITY, 0.0,
                    candidate.qualityCost(), Double.NEGATIVE_INFINITY, 0);
        }
        return scoreInternal(context, candidate.id(), candidate.qualityCost(), candidate.switchingCost(),
                null, explorationWeight, allowExploration, qualityWeight);
    }

    public List<ActionScore> score(
            String context,
            List<ActionCandidate> candidates,
            double[] featureVector,
            boolean allowExploration,
            double qualityWeight
    ) {
        Objects.requireNonNull(candidates);
        double explorationWeight = allowExploration ? DEFAULT_EXPLORATION_WEIGHT : 0.0;
        List<ActionScore> scores = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            ActionCandidate candidate = Objects.requireNonNull(candidates.get(i));
            if (!candidate.permitted()) {
                scores.add(new ActionScore(candidate.id(), Double.NEGATIVE_INFINITY, 0.0,
                        candidate.qualityCost(), Double.NEGATIVE_INFINITY, 0));
            } else {
                scores.add(scoreInternal(context, candidate.id(), candidate.qualityCost(), candidate.switchingCost(),
                        featureVector, explorationWeight, allowExploration, qualityWeight));
            }
        }
        return scores;
    }

    /**
     * Allocation-free primitive scoring for the controller hot loop.
     */
    public double scoreNetUtility(
            String context,
            ActionCandidate candidate,
            double[] features,
            double explorationWeight,
            double maxQualityCost,
            boolean allowExploration
    ) {
        return scoreNetUtility(context, candidate, features, explorationWeight, maxQualityCost,
                allowExploration, DEFAULT_QUALITY_WEIGHT);
    }

    public double scoreNetUtility(
            String context,
            ActionCandidate candidate,
            double[] features,
            double explorationWeight,
            double maxQualityCost,
            boolean allowExploration,
            double qualityWeight
    ) {
        Objects.requireNonNull(candidate);
        return scoreNetUtility(context, candidate.id(), candidate.qualityCost(), candidate.switchingCost(),
                candidate.permitted(), features, explorationWeight, maxQualityCost, allowExploration, qualityWeight);
    }

    /**
     * Zero-allocation primitive scoring overload avoiding {@link ActionCandidate} allocation.
     */
    public double scoreNetUtility(
            String context,
            String actionId,
            double qualityCost,
            double switchingCost,
            boolean permitted,
            double[] features,
            double explorationWeight,
            double maxQualityCost,
            boolean allowExploration,
            double qualityWeight
    ) {
        if (actionId == null || !permitted || qualityCost > maxQualityCost) {
            return Double.NEGATIVE_INFINITY;
        }
        return computeNetUtility(context, actionId, qualityCost, switchingCost,
                features, explorationWeight, allowExploration, qualityWeight);
    }

    private ActionScore scoreInternal(
            String context,
            String actionId,
            double qualityCost,
            double switchingCost,
            double[] features,
            double explorationWeight,
            boolean allowExploration,
            double qualityWeight
    ) {
        Map<String, AdaptiveController.Estimate> ctxEst = byContextEstimates.get(context);
        AdaptiveController.Estimate est = ctxEst != null ? ctxEst.get(actionId) : null;
        Map<String, DiscountedStat> ctxDisc = byContextDiscounted.get(context);
        DiscountedStat disc = ctxDisc != null ? ctxDisc.get(actionId) : null;
        LinModel lin = validFeatures(features) ? linModels.get(actionId) : null;

        int obs = est != null ? est.count() : 0;
        if (obs == 0 && (lin == null || lin.updates == 0)) {
            double bonus = allowExploration ? Math.max(0.5, explorationWeight * 2.5) : Double.NEGATIVE_INFINITY;
            double net = bonus - qualityCost - switchingCost;
            return new ActionScore(actionId, 0.0, bonus, qualityCost, net, 0);
        }

        double expectedBenefit = computeExpectedBenefit(est, disc, lin, features);
        double uncertainty = computeUncertainty(est, lin, features, explorationWeight, allowExploration);
        double safeQualityWeight = Double.isFinite(qualityWeight) && qualityWeight >= 0.0 ? qualityWeight : DEFAULT_QUALITY_WEIGHT;
        double qualityPenalty = qualityCost * safeQualityWeight;
        double net = expectedBenefit + uncertainty - qualityPenalty - switchingCost;
        return new ActionScore(actionId, expectedBenefit, uncertainty, qualityPenalty, net, obs);
    }

    private double computeNetUtility(
            String context,
            String actionId,
            double qualityCost,
            double switchingCost,
            double[] features,
            double explorationWeight,
            boolean allowExploration,
            double qualityWeight
    ) {
        Map<String, AdaptiveController.Estimate> ctxEst = byContextEstimates.get(context);
        AdaptiveController.Estimate est = ctxEst != null ? ctxEst.get(actionId) : null;
        Map<String, DiscountedStat> ctxDisc = byContextDiscounted.get(context);
        DiscountedStat disc = ctxDisc != null ? ctxDisc.get(actionId) : null;
        LinModel lin = validFeatures(features) ? linModels.get(actionId) : null;

        int obs = est != null ? est.count() : 0;
        if (obs == 0 && (lin == null || lin.updates == 0)) {
            double bonus = allowExploration ? Math.max(0.5, explorationWeight * 2.5) : Double.NEGATIVE_INFINITY;
            return bonus - qualityCost - switchingCost;
        }

        double expectedBenefit = computeExpectedBenefit(est, disc, lin, features);
        double uncertainty = computeUncertainty(est, lin, features, explorationWeight, allowExploration);
        double safeQualityWeight = Double.isFinite(qualityWeight) && qualityWeight >= 0.0 ? qualityWeight : DEFAULT_QUALITY_WEIGHT;
        double qualityPenalty = qualityCost * safeQualityWeight;
        return expectedBenefit + uncertainty - qualityPenalty - switchingCost;
    }

    private double computeExpectedBenefit(
            AdaptiveController.Estimate est,
            DiscountedStat disc,
            LinModel lin,
            double[] features
    ) {
        double empMean = disc != null && disc.weightSum > 0.0 ? disc.mean() : (est != null ? est.mean() : 0.0);
        if (lin == null || lin.updates == 0) {
            return empMean;
        }
        for (int i = 0; i < DIM; i++) {
            scratchX[i] = clamp01(features[i]);
        }
        double linMean = lin.predict(scratchX);
        int obs = est != null ? est.count() : 0;
        if (obs == 0) {
            return linMean;
        }
        double w = Math.min(1.0, lin.updates / 8.0) * 0.65;
        return (1.0 - w) * empMean + w * linMean;
    }

    private double computeUncertainty(
            AdaptiveController.Estimate est,
            LinModel lin,
            double[] features,
            double explorationWeight,
            boolean allowExploration
    ) {
        double empUcb = computeEmpiricalUncertainty(est, explorationWeight, allowExploration);
        if (lin == null || lin.updates == 0) {
            return empUcb;
        }
        for (int i = 0; i < DIM; i++) {
            scratchX[i] = clamp01(features[i]);
        }
        double linStd = lin.uncertainty(scratchX, scratchAx);
        double linUcb = allowExploration ? explorationWeight * linStd : -linStd;
        int obs = est != null ? est.count() : 0;
        if (obs == 0) {
            return linUcb;
        }
        double w = Math.min(1.0, lin.updates / 8.0) * 0.65;
        return (1.0 - w) * empUcb + w * linUcb;
    }

    private double computeEmpiricalUncertainty(
            AdaptiveController.Estimate est,
            double explorationWeight,
            boolean allowExploration
    ) {
        if (est == null || est.count() == 0) {
            return allowExploration ? Math.max(0.5, explorationWeight * 2.5) : 0.0;
        }
        double se = est.count() >= 2 ? Math.sqrt((est.m2() / (est.count() - 1)) / est.count()) : 1.0;
        return allowExploration
                ? explorationWeight * Math.sqrt(Math.log(Math.max(2, totalTrials + 1)) / est.count())
                : -2.0 * se;
    }

    public Map<String, AdaptiveController.Estimate> snapshot() {
        Map<String, AdaptiveController.Estimate> flat = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, AdaptiveController.Estimate>> ctxEntry : byContextEstimates.entrySet()) {
            String ctx = ctxEntry.getKey();
            for (Map.Entry<String, AdaptiveController.Estimate> actEntry : ctxEntry.getValue().entrySet()) {
                flat.put(ctx + ":" + actEntry.getKey(), actEntry.getValue());
            }
        }
        return Map.copyOf(flat);
    }

    public void restore(Map<String, AdaptiveController.Estimate> values) {
        byContextEstimates.clear();
        byContextDiscounted.clear();
        linModels.clear();
        totalTrials = 0;
        if (values != null) {
            for (Map.Entry<String, AdaptiveController.Estimate> entry : values.entrySet()) {
                AdaptiveController.Estimate e = entry.getValue();
                if (e != null) {
                    totalTrials += e.count();
                    DiscountedStat stat = new DiscountedStat();
                    stat.seed(e.mean(), Math.min(e.count(), 16));
                    int sep = entry.getKey().indexOf(':');
                    if (sep > 0 && sep + 1 < entry.getKey().length()) {
                        String ctx = entry.getKey().substring(0, sep);
                        String act = entry.getKey().substring(sep + 1);
                        byContextEstimates.computeIfAbsent(ctx, k -> new LinkedHashMap<>()).put(act, e);
                        byContextDiscounted.computeIfAbsent(ctx, k -> new LinkedHashMap<>()).put(act, stat);
                    }
                }
            }
        }
    }

    public void clear() {
        byContextEstimates.clear();
        byContextDiscounted.clear();
        linModels.clear();
        totalTrials = 0;
    }

    /**
     * Exact Ridge regression reference solver {@code (X^T X + lambda I) theta = X^T y}
     * via Gaussian elimination with partial pivoting for numerical equivalence testing against {@link LinModel}.
     */
    public static double[] solveRidgeReference(double[][] X, double[] y, double lambda) {
        if (X == null || y == null || X.length != y.length || !Double.isFinite(lambda) || lambda <= 0.0) {
            throw new IllegalArgumentException("invalid ridge regression inputs");
        }
        if (X.length == 0) {
            return new double[0];
        }
        int n = X.length;
        int d = X[0].length;
        if (d == 0) {
            return new double[0];
        }
        double[][] a = new double[d][d];
        double[] b = new double[d];
        for (int i = 0; i < d; i++) {
            a[i][i] = lambda;
        }
        for (int row = 0; row < n; row++) {
            double[] xr = X[row];
            if (xr == null || xr.length != d || !Double.isFinite(y[row])) {
                throw new IllegalArgumentException("inconsistent feature row or non-finite target");
            }
            double yr = y[row];
            for (int i = 0; i < d; i++) {
                double xi = xr[i];
                if (!Double.isFinite(xi)) {
                    throw new IllegalArgumentException("non-finite feature");
                }
                b[i] += xi * yr;
                for (int j = i; j < d; j++) {
                    a[i][j] += xi * xr[j];
                }
            }
        }
        for (int i = 0; i < d; i++) {
            for (int j = 0; j < i; j++) {
                a[i][j] = a[j][i];
            }
        }
        // Gaussian elimination with partial pivoting.
        for (int col = 0; col < d; col++) {
            int pivot = col;
            double maxAbs = Math.abs(a[col][col]);
            for (int row = col + 1; row < d; row++) {
                double abs = Math.abs(a[row][col]);
                if (abs > maxAbs) {
                    maxAbs = abs;
                    pivot = row;
                }
            }
            if (maxAbs < 1e-12) {
                throw new IllegalStateException("singular ridge system");
            }
            if (pivot != col) {
                double[] tmpRow = a[col];
                a[col] = a[pivot];
                a[pivot] = tmpRow;
                double tmpB = b[col];
                b[col] = b[pivot];
                b[pivot] = tmpB;
            }
            double diag = a[col][col];
            for (int row = col + 1; row < d; row++) {
                double factor = a[row][col] / diag;
                if (factor != 0.0) {
                    for (int j = col; j < d; j++) {
                        a[row][j] -= factor * a[col][j];
                    }
                    b[row] -= factor * b[col];
                }
            }
        }
        double[] theta = new double[d];
        for (int i = d - 1; i >= 0; i--) {
            double sum = b[i];
            for (int j = i + 1; j < d; j++) {
                sum -= a[i][j] * theta[j];
            }
            theta[i] = sum / a[i][i];
        }
        return theta;
    }

    private static boolean validFeatures(double[] features) {
        if (features == null || features.length < DIM) {
            return false;
        }
        for (int i = 0; i < DIM; i++) {
            if (!Double.isFinite(features[i])) {
                return false;
            }
        }
        return true;
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static final class DiscountedStat {
        double weightedSum;
        double weightSum;

        void add(double reward) {
            weightedSum = GAMMA * weightedSum + reward;
            weightSum = GAMMA * weightSum + 1.0;
        }

        void seed(double mean, double weight) {
            this.weightedSum = mean * weight;
            this.weightSum = weight;
        }

        double mean() {
            return weightSum > 0.0 ? weightedSum / weightSum : 0.0;
        }
    }

    private static final class LinModel {
        final double[][] aInv = new double[DIM][DIM];
        final double[] b = new double[DIM];
        final double[] theta = new double[DIM];
        int updates;

        LinModel() {
            reset();
        }

        void reset() {
            for (int i = 0; i < DIM; i++) {
                Arrays.fill(aInv[i], 0.0);
                aInv[i][i] = 1.0 / LAMBDA;
                b[i] = 0.0;
                theta[i] = 0.0;
            }
            updates = 0;
        }

        double predict(double[] x) {
            double sum = 0.0;
            for (int i = 0; i < DIM; i++) {
                sum += theta[i] * x[i];
            }
            return Double.isFinite(sum) ? sum : 0.0;
        }

        double uncertainty(double[] x, double[] scratchAx) {
            double xAx = 0.0;
            for (int i = 0; i < DIM; i++) {
                double rowDot = 0.0;
                double[] row = aInv[i];
                for (int j = 0; j < DIM; j++) {
                    rowDot += row[j] * x[j];
                }
                scratchAx[i] = rowDot;
                xAx += x[i] * rowDot;
            }
            if (!Double.isFinite(xAx) || xAx < 0.0) {
                return 0.0;
            }
            return Math.sqrt(xAx);
        }

        void update(double[] x, double reward, double[] scratchAx) {
            // Pull aInv toward (1/LAMBDA)*I by (1 - GAMMA) to preserve strict positive definiteness
            // and bounded eigenvalues in orthogonal directions, then apply Sherman-Morrison.
            double forget = 1.0 - GAMMA;
            double priorDiag = forget * (1.0 / LAMBDA);
            double denom = 1.0;
            for (int i = 0; i < DIM; i++) {
                double rowDot = 0.0;
                double[] row = aInv[i];
                for (int j = 0; j < DIM; j++) {
                    double p = row[j] * GAMMA + (i == j ? priorDiag : 0.0);
                    row[j] = p;
                    rowDot += p * x[j];
                }
                scratchAx[i] = rowDot;
                denom += x[i] * rowDot;
            }
            if (!Double.isFinite(denom) || denom <= 1e-9) {
                reset();
                return;
            }
            double invDenom = 1.0 / denom;
            for (int i = 0; i < DIM; i++) {
                double[] row = aInv[i];
                double axi = scratchAx[i];
                for (int j = 0; j < DIM; j++) {
                    double next = row[j] - (axi * scratchAx[j]) * invDenom;
                    if (!Double.isFinite(next)) {
                        reset();
                        return;
                    }
                    row[j] = next;
                }
            }
            // Symmetrize to prevent floating-point asymmetry and bound diagonal covariance eigenvalues.
            for (int i = 0; i < DIM; i++) {
                aInv[i][i] = Math.max(DIAG_FLOOR, Math.min(DIAG_CEIL, aInv[i][i]));
                for (int j = i + 1; j < DIM; j++) {
                    double sym = 0.5 * (aInv[i][j] + aInv[j][i]);
                    aInv[i][j] = sym;
                    aInv[j][i] = sym;
                }
            }
            // Update b = gamma * b + reward * x and solve theta = aInv * b.
            double normSq = 0.0;
            for (int i = 0; i < DIM; i++) {
                double nextB = GAMMA * b[i] + reward * x[i];
                if (!Double.isFinite(nextB)) {
                    reset();
                    return;
                }
                b[i] = nextB;
            }
            for (int i = 0; i < DIM; i++) {
                double sum = 0.0;
                double[] row = aInv[i];
                for (int j = 0; j < DIM; j++) {
                    sum += row[j] * b[j];
                }
                if (!Double.isFinite(sum)) {
                    reset();
                    return;
                }
                theta[i] = sum;
                normSq += sum * sum;
            }
            if (normSq > MAX_THETA_NORM * MAX_THETA_NORM) {
                double scale = MAX_THETA_NORM / Math.sqrt(normSq);
                for (int i = 0; i < DIM; i++) {
                    theta[i] *= scale;
                }
            }
            updates++;
        }
    }
}
