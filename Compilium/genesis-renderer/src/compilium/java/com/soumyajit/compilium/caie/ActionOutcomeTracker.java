package com.soumyajit.compilium.caie;

import java.util.Arrays;

/**
 * Lightweight, bounded, thread-confined closed-loop outcome tracker for runtime-adjustable CAIE actions.
 *
 * <p>Uses fixed primitive arrays with zero heap allocations in the steady-state hot path
 * ({@link #recordBaselineSample}, {@link #canApply}, {@link #beginTrial}, {@link #recordPostSample},
 * {@link #evaluateTrial}, {@link #isSuspended}, {@link #suspendedActionCount}).
 *
 * <p>Distinguishes genuine benefit from workload shifts by comparing pre-action and post-action
 * workload regime and mean pressure ratio; if the workload drifted beyond threshold, the trial is
 * marked {@link OutcomeVerdict#INCONCLUSIVE} and does not penalize or suspend the action.
 * Repeated ineffective or regressing actions incur exponential-backoff suspension cooldowns to
 * prevent oscillation and thrashing.
 */
public final class ActionOutcomeTracker {
    public enum OutcomeVerdict {
        PENDING,
        RETAIN,
        REVERT,
        SUSPEND,
        INCONCLUSIVE
    }

    /** On-demand diagnostic snapshot (allocated only when requested via {@link #lastEvaluation()}). */
    public record EvaluationResult(
            int actionSlot,
            OutcomeVerdict verdict,
            double preSummaryMs,
            double postSummaryMs,
            double benefitMs,
            int suspensionCount,
            long cooldownUntilNanos,
            String reason
    ) { }

    public static final int DEFAULT_MAX_ACTIONS = 16;
    public static final int DEFAULT_WINDOW_CAPACITY = 64;
    public static final int DEFAULT_MIN_SAMPLES = 12;
    public static final double DEFAULT_MIN_BENEFIT_MS = 0.5;
    public static final double DEFAULT_MAX_REGRESSION_MS = 0.5;
    public static final double DEFAULT_WORKLOAD_DRIFT_THRESHOLD = 0.25;
    public static final long DEFAULT_BASE_COOLDOWN_NANOS = 30_000_000_000L;
    public static final long DEFAULT_MAX_COOLDOWN_NANOS = 600_000_000_000L;
    public static final int DEFAULT_SUSPEND_AFTER_FAILURES = 2;

    private static final double EWMA_ALPHA = 0.20;
    private static final double MAX_PLAUSIBLE_MS = 10_000.0;
    private static final int MAX_BACKOFF_SHIFT = 10;

    private final int maxActions;
    private final int windowCapacity;
    private final int minSamples;
    private final double minBenefitMs;
    private final double maxRegressionMs;
    private final double workloadDriftThreshold;
    private final long baseCooldownNanos;
    private final long maxCooldownNanos;
    private final int suspendAfterFailures;

    // Fixed primitive ring buffer for pre-action baseline window.
    private final double[] baselineMs;
    private final double[] baselinePressure;
    private final int[] baselineRegime;
    private int baselineHead;
    private int baselineCount;
    private double baselineEwma;
    private boolean baselineEwmaInit;

    // Fixed primitive buffer for active post-action window.
    private final double[] postMs;
    private final double[] postPressure;
    private final int[] postRegime;
    private int postCount;
    private double postEwma;
    private boolean postEwmaInit;

    // Reusable sort buffer for exact bounded median computation (zero per-call allocation).
    private final double[] scratch;

    // Per-action bounded state arrays.
    private final int[] failureCounts;
    private final int[] suspensionCounts;
    private final boolean[] suspended;
    private final long[] cooldownUntilNanos;

    // Snapshot captured at trial start.
    private int activeTrialSlot = -1;
    private long trialStartNanos;
    private double preSnapshotSummaryMs;
    private double preSnapshotEwmaMs;
    private double preSnapshotMedianMs;
    private double preSnapshotMeanPressure;
    private int preSnapshotRegime;

    // Last completed evaluation metadata (primitive/constant strings only on hot path).
    private int lastEvalSlot = -1;
    private OutcomeVerdict lastVerdict = OutcomeVerdict.PENDING;
    private double lastPreSummaryMs = Double.NaN;
    private double lastPostSummaryMs = Double.NaN;
    private double lastBenefitMs = Double.NaN;
    private long lastEvalCooldownUntilNanos;
    private String lastReason = "none";

    public ActionOutcomeTracker() {
        this(
                DEFAULT_MAX_ACTIONS,
                DEFAULT_WINDOW_CAPACITY,
                DEFAULT_MIN_SAMPLES,
                DEFAULT_MIN_BENEFIT_MS,
                DEFAULT_MAX_REGRESSION_MS,
                DEFAULT_WORKLOAD_DRIFT_THRESHOLD,
                DEFAULT_BASE_COOLDOWN_NANOS,
                DEFAULT_MAX_COOLDOWN_NANOS,
                DEFAULT_SUSPEND_AFTER_FAILURES
        );
    }

    public ActionOutcomeTracker(
            int maxActions,
            int windowCapacity,
            int minSamples,
            double minBenefitMs,
            double maxRegressionMs,
            double workloadDriftThreshold,
            long baseCooldownNanos,
            long maxCooldownNanos,
            int suspendAfterFailures
    ) {
        if (maxActions < 1 || maxActions > 64) {
            throw new IllegalArgumentException("maxActions must be in [1, 64]");
        }
        if (windowCapacity < 4 || windowCapacity > 512) {
            throw new IllegalArgumentException("windowCapacity must be in [4, 512]");
        }
        if (minSamples < 2 || minSamples > windowCapacity) {
            throw new IllegalArgumentException("minSamples must be in [2, windowCapacity]");
        }
        if (!Double.isFinite(minBenefitMs) || minBenefitMs < 0.0) {
            throw new IllegalArgumentException("minBenefitMs must be finite and >= 0");
        }
        if (!Double.isFinite(maxRegressionMs) || maxRegressionMs < 0.0) {
            throw new IllegalArgumentException("maxRegressionMs must be finite and >= 0");
        }
        if (!Double.isFinite(workloadDriftThreshold) || workloadDriftThreshold < 0.0) {
            throw new IllegalArgumentException("workloadDriftThreshold must be finite and >= 0");
        }
        if (baseCooldownNanos <= 0L || maxCooldownNanos < baseCooldownNanos) {
            throw new IllegalArgumentException("invalid cooldown bounds");
        }
        if (suspendAfterFailures < 1) {
            throw new IllegalArgumentException("suspendAfterFailures must be >= 1");
        }

        this.maxActions = maxActions;
        this.windowCapacity = windowCapacity;
        this.minSamples = minSamples;
        this.minBenefitMs = minBenefitMs;
        this.maxRegressionMs = maxRegressionMs;
        this.workloadDriftThreshold = workloadDriftThreshold;
        this.baseCooldownNanos = baseCooldownNanos;
        this.maxCooldownNanos = maxCooldownNanos;
        this.suspendAfterFailures = suspendAfterFailures;

        this.baselineMs = new double[windowCapacity];
        this.baselinePressure = new double[windowCapacity];
        this.baselineRegime = new int[windowCapacity];

        this.postMs = new double[windowCapacity];
        this.postPressure = new double[windowCapacity];
        this.postRegime = new int[windowCapacity];

        this.scratch = new double[windowCapacity];

        this.failureCounts = new int[maxActions];
        this.suspensionCounts = new int[maxActions];
        this.suspended = new boolean[maxActions];
        this.cooldownUntilNanos = new long[maxActions];
    }

    /**
     * Records a baseline observation into the bounded pre-action ring buffer.
     * Invalid (non-finite, non-positive, or implausible) samples are ignored.
     */
    public boolean recordBaselineSample(double frameMs, double workloadPressure, int workloadRegime) {
        if (!validFrameMs(frameMs) || !validPressure(workloadPressure)) {
            return false;
        }
        baselineMs[baselineHead] = frameMs;
        baselinePressure[baselineHead] = workloadPressure;
        baselineRegime[baselineHead] = workloadRegime;
        baselineHead = (baselineHead + 1) % windowCapacity;
        if (baselineCount < windowCapacity) {
            baselineCount++;
        }
        if (!baselineEwmaInit) {
            baselineEwma = frameMs;
            baselineEwmaInit = true;
        } else {
            baselineEwma += EWMA_ALPHA * (frameMs - baselineEwma);
        }
        return true;
    }

    /** Returns true if {@code actionSlot} is eligible to begin an evaluation trial at {@code nowNanos}. */
    public boolean canApply(int actionSlot, long nowNanos) {
        if (!validSlot(actionSlot) || activeTrialSlot != -1) {
            return false;
        }
        return nowNanos >= cooldownUntilNanos[actionSlot];
    }

    /**
     * Snapshots the bounded pre-action observation window and begins post-action evaluation
     * for {@code actionSlot}. Returns false if ineligible or baseline lacks {@code minSamples}.
     */
    public boolean beginTrial(int actionSlot, long nowNanos) {
        if (!canApply(actionSlot, nowNanos) || baselineCount < minSamples) {
            return false;
        }
        double median = computeMedian(baselineMs, baselineCount);
        double ewma = baselineEwmaInit ? baselineEwma : median;
        double pressureSum = 0.0;
        for (int i = 0; i < baselineCount; i++) {
            pressureSum += baselinePressure[i];
        }
        int latestIdx = (baselineHead - 1 + windowCapacity) % windowCapacity;

        activeTrialSlot = actionSlot;
        trialStartNanos = nowNanos;
        preSnapshotEwmaMs = ewma;
        preSnapshotMedianMs = median;
        preSnapshotSummaryMs = 0.5 * ewma + 0.5 * median;
        preSnapshotMeanPressure = pressureSum / baselineCount;
        preSnapshotRegime = baselineRegime[latestIdx];

        postCount = 0;
        postEwma = 0.0;
        postEwmaInit = false;
        lastVerdict = OutcomeVerdict.PENDING;
        lastReason = "awaiting post-action samples";
        return true;
    }

    /**
     * Records a post-action observation for the active trial.
     * Returns true when the post-action window has accumulated at least {@code minSamples}.
     */
    public boolean recordPostSample(double frameMs, double workloadPressure, int workloadRegime) {
        if (activeTrialSlot == -1 || !validFrameMs(frameMs) || !validPressure(workloadPressure)) {
            return false;
        }
        if (postCount < windowCapacity) {
            postMs[postCount] = frameMs;
            postPressure[postCount] = workloadPressure;
            postRegime[postCount] = workloadRegime;
            postCount++;
        } else {
            // Bounded FIFO shift so post-action window reflects the most recent observations.
            System.arraycopy(postMs, 1, postMs, 0, windowCapacity - 1);
            System.arraycopy(postPressure, 1, postPressure, 0, windowCapacity - 1);
            System.arraycopy(postRegime, 1, postRegime, 0, windowCapacity - 1);
            postMs[windowCapacity - 1] = frameMs;
            postPressure[windowCapacity - 1] = workloadPressure;
            postRegime[windowCapacity - 1] = workloadRegime;
        }
        if (!postEwmaInit) {
            postEwma = frameMs;
            postEwmaInit = true;
        } else {
            postEwma += EWMA_ALPHA * (frameMs - postEwma);
        }
        return postCount >= minSamples;
    }

    /**
     * Evaluates the active trial once post-action samples are collected.
     * Returns {@link OutcomeVerdict#PENDING} if no complete post-action window is ready.
     */
    public OutcomeVerdict evaluateTrial(long nowNanos) {
        if (activeTrialSlot == -1 || postCount < minSamples) {
            return OutcomeVerdict.PENDING;
        }
        int slot = activeTrialSlot;

        if (nowNanos < trialStartNanos) {
            return finishTrial(slot, OutcomeVerdict.INCONCLUSIVE, Double.NaN, Double.NaN,
                    cooldownUntilNanos[slot], "clock moved backwards");
        }

        // Check for workload regime or pressure drift before attributing benefit/harm to the action.
        double postPressureSum = 0.0;
        int regimeMismatchCount = 0;
        for (int i = 0; i < postCount; i++) {
            postPressureSum += postPressure[i];
            if (postRegime[i] != preSnapshotRegime) {
                regimeMismatchCount++;
            }
        }
        double postMeanPressure = postPressureSum / postCount;
        double denom = Math.max(0.05, Math.abs(preSnapshotMeanPressure));
        double relativePressureDrift = Math.abs(postMeanPressure - preSnapshotMeanPressure) / denom;
        boolean regimeShifted = regimeMismatchCount * 2 > postCount;

        double postMedian = computeMedian(postMs, postCount);
        double postSummary = 0.5 * postEwma + 0.5 * postMedian;
        double benefit = preSnapshotSummaryMs - postSummary;

        if (regimeShifted || relativePressureDrift > workloadDriftThreshold) {
            String reason = regimeShifted ? "workload regime shifted" : "workload pressure shifted";
            return finishTrial(slot, OutcomeVerdict.INCONCLUSIVE, postSummary, benefit,
                    cooldownUntilNanos[slot], reason);
        }

        if (benefit >= minBenefitMs) {
            // Genuine benefit: clear failure streak and suspension flag for this action.
            failureCounts[slot] = 0;
            suspended[slot] = false;
            cooldownUntilNanos[slot] = 0L;
            return finishTrial(slot, OutcomeVerdict.RETAIN, postSummary, benefit,
                    0L, "measurable improvement");
        }

        // Ineffective or regressing outcome: apply exponential backoff cooldown.
        int failures = ++failureCounts[slot];
        long cooldown = computeBackoffNanos(failures);
        long until = safeAdd(nowNanos, cooldown);
        cooldownUntilNanos[slot] = until;

        if (failures >= suspendAfterFailures) {
            suspended[slot] = true;
            suspensionCounts[slot]++;
            String reason = benefit <= -maxRegressionMs
                    ? "repeated regression; action suspended"
                    : "repeatedly ineffective; action suspended";
            return finishTrial(slot, OutcomeVerdict.SUSPEND, postSummary, benefit, until, reason);
        }

        String reason = benefit <= -maxRegressionMs ? "frame time regressed" : "insufficient benefit";
        return finishTrial(slot, OutcomeVerdict.REVERT, postSummary, benefit, until, reason);
    }

    /** Cancels any active trial without altering failure counts or cooldowns. */
    public void cancelTrial() {
        if (activeTrialSlot == -1) {
            return;
        }
        activeTrialSlot = -1;
        postCount = 0;
        postEwma = 0.0;
        postEwmaInit = false;
        lastVerdict = OutcomeVerdict.INCONCLUSIVE;
        lastReason = "trial cancelled";
    }

    /** Clears baseline samples (e.g., on world/dimension transition) while keeping suspension state. */
    public void resetBaseline() {
        baselineHead = 0;
        baselineCount = 0;
        baselineEwma = 0.0;
        baselineEwmaInit = false;
    }

    /** Resets all observation windows, trial state, failure counts, and suspension cooldowns. */
    public void reset() {
        resetBaseline();
        postCount = 0;
        postEwma = 0.0;
        postEwmaInit = false;
        activeTrialSlot = -1;
        trialStartNanos = 0L;
        preSnapshotSummaryMs = 0.0;
        preSnapshotEwmaMs = 0.0;
        preSnapshotMedianMs = 0.0;
        preSnapshotMeanPressure = 0.0;
        preSnapshotRegime = 0;
        Arrays.fill(failureCounts, 0);
        Arrays.fill(suspensionCounts, 0);
        Arrays.fill(suspended, false);
        Arrays.fill(cooldownUntilNanos, 0L);
        lastEvalSlot = -1;
        lastVerdict = OutcomeVerdict.PENDING;
        lastPreSummaryMs = Double.NaN;
        lastPostSummaryMs = Double.NaN;
        lastBenefitMs = Double.NaN;
        lastEvalCooldownUntilNanos = 0L;
        lastReason = "none";
    }

    public boolean isSuspended(int actionSlot, long nowNanos) {
        return validSlot(actionSlot) && suspended[actionSlot] && nowNanos < cooldownUntilNanos[actionSlot];
    }

    public int suspendedActionCount(long nowNanos) {
        int count = 0;
        for (int i = 0; i < maxActions; i++) {
            if (suspended[i] && nowNanos < cooldownUntilNanos[i]) {
                count++;
            }
        }
        return count;
    }

    public long cooldownUntilNanos(int actionSlot) {
        return validSlot(actionSlot) ? cooldownUntilNanos[actionSlot] : 0L;
    }

    public int failureCount(int actionSlot) {
        return validSlot(actionSlot) ? failureCounts[actionSlot] : 0;
    }

    public int suspensionCount(int actionSlot) {
        return validSlot(actionSlot) ? suspensionCounts[actionSlot] : 0;
    }

    public int maxActions() { return maxActions; }
    public int activeTrialSlot() { return activeTrialSlot; }
    public int baselineSampleCount() { return baselineCount; }
    public int postSampleCount() { return postCount; }
    public OutcomeVerdict lastVerdict() { return lastVerdict; }
    public String lastReason() { return lastReason; }
    public double lastPreSummaryMs() { return lastPreSummaryMs; }
    public double lastPostSummaryMs() { return lastPostSummaryMs; }
    public double lastBenefitMs() { return lastBenefitMs; }
    public double preSnapshotEwmaMs() { return preSnapshotEwmaMs; }
    public double preSnapshotMedianMs() { return preSnapshotMedianMs; }

    public EvaluationResult lastEvaluation() {
        return new EvaluationResult(
                lastEvalSlot,
                lastVerdict,
                lastPreSummaryMs,
                lastPostSummaryMs,
                lastBenefitMs,
                validSlot(lastEvalSlot) ? suspensionCounts[lastEvalSlot] : 0,
                lastEvalCooldownUntilNanos,
                lastReason
        );
    }

    private OutcomeVerdict finishTrial(
            int slot,
            OutcomeVerdict verdict,
            double postSummary,
            double benefit,
            long cooldownUntil,
            String reason
    ) {
        lastEvalSlot = slot;
        lastVerdict = verdict;
        lastPreSummaryMs = preSnapshotSummaryMs;
        lastPostSummaryMs = postSummary;
        lastBenefitMs = benefit;
        lastEvalCooldownUntilNanos = cooldownUntil;
        lastReason = reason;

        activeTrialSlot = -1;
        postCount = 0;
        postEwma = 0.0;
        postEwmaInit = false;
        return verdict;
    }

    private double computeMedian(double[] source, int length) {
        System.arraycopy(source, 0, scratch, 0, length);
        Arrays.sort(scratch, 0, length);
        int mid = length >>> 1;
        if ((length & 1) == 0) {
            return 0.5 * (scratch[mid - 1] + scratch[mid]);
        }
        return scratch[mid];
    }

    private long computeBackoffNanos(int failures) {
        int shift = Math.min(MAX_BACKOFF_SHIFT, Math.max(0, failures - 1));
        long maxSafe = maxCooldownNanos >> shift;
        if (baseCooldownNanos > maxSafe) {
            return maxCooldownNanos;
        }
        return Math.min(maxCooldownNanos, baseCooldownNanos << shift);
    }

    private boolean validSlot(int slot) {
        return slot >= 0 && slot < maxActions;
    }

    private static boolean validFrameMs(double ms) {
        return Double.isFinite(ms) && ms > 0.0 && ms <= MAX_PLAUSIBLE_MS;
    }

    private static boolean validPressure(double pressure) {
        return Double.isFinite(pressure) && pressure >= 0.0 && pressure <= 1_000.0;
    }

    private static long safeAdd(long a, long b) {
        if (b > 0 && a > Long.MAX_VALUE - b) {
            return Long.MAX_VALUE;
        }
        return a + b;
    }
}
