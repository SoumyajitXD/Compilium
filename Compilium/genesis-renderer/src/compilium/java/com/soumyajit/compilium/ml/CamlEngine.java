package com.soumyajit.compilium.ml;

import java.util.Arrays;

/**
 * Client-side CAML facade providing zero-allocation online frame-time prediction,
 * confidence calibration, workload classification, lifecycle isolation, and
 * bounded memory footprint (well under 256 KiB).
 *
 * <p>Strictly pure Java 17, deterministic, side-safe, and isolated from
 * {@link ServerCamlPredictor}.
 */
public final class CamlEngine {
    public static final double DEFAULT_TARGET_BUDGET_MS = 1000.0 / 60.0;
    public static final int DEFAULT_UPDATE_STRIDE = 1;
    public static final int FRAME_HISTORY_CAPACITY = 32;
    public static final int SUSTAINED_OVERLOAD_FRAMES = 10;
    public static final long MAX_MEMORY_BUDGET_BYTES = 256L * 1024L;

    private final FeatureNormalizer normalizer;
    private final OnlineRidgePredictor predictor;
    private final HeuristicWorkloadClassifier heuristicClassifier;
    private final OnlineWorkloadClassifier onlineClassifier;

    // Fixed reusable buffers (zero steady-state allocation)
    private final FeatureVector scratchInput;
    private final double[] curNormalized;
    private final double[] prevNormalized;
    private final double[] classProbs;
    private final double[] frameHistory;
    private final CamlPrediction lastPrediction;

    private double targetBudgetMs;
    private int updateStride;
    private boolean useLearnedClassifier;
    private boolean autoPseudoLabelClassifier;

    private long observationCount;
    private long strideCounter;
    private int historyIndex;
    private int historyCount;
    private int consecutiveOverloadFrames;
    private int consecutiveSettledOutliers;
    private int consecutiveWorkloadOutliers;
    private boolean hasPendingSample;
    private double lastEwmaBaselineMs;
    private double lastRawFrameMs;

    public CamlEngine() {
        this(DEFAULT_TARGET_BUDGET_MS, DEFAULT_UPDATE_STRIDE);
    }

    public CamlEngine(double targetBudgetMs, int updateStride) {
        if (!(targetBudgetMs > 0.0) || !Double.isFinite(targetBudgetMs)) {
            throw new IllegalArgumentException("targetBudgetMs must be finite and > 0");
        }
        if (updateStride < 1) {
            throw new IllegalArgumentException("updateStride must be >= 1");
        }
        this.normalizer = FeatureNormalizer.createClientNormalizer();
        this.predictor = new OnlineRidgePredictor(
                FeatureVector.CLIENT_FEATURE_COUNT,
                0.08,
                0.025,
                1e-3,
                6.0,
                25.0,
                0.05,
                20,
                0.1,
                1000.0
        );
        this.heuristicClassifier = new HeuristicWorkloadClassifier();
        this.onlineClassifier = new OnlineWorkloadClassifier(FeatureVector.CLIENT_FEATURE_COUNT);

        this.scratchInput = FeatureVector.forClient();
        this.curNormalized = new double[FeatureVector.CLIENT_FEATURE_COUNT];
        this.prevNormalized = new double[FeatureVector.CLIENT_FEATURE_COUNT];
        this.classProbs = new double[WorkloadCategory.COUNT];
        this.frameHistory = new double[FRAME_HISTORY_CAPACITY];
        this.lastPrediction = new CamlPrediction();

        this.targetBudgetMs = targetBudgetMs;
        this.updateStride = updateStride;
        this.useLearnedClassifier = true;
        this.autoPseudoLabelClassifier = false;
    }

    /**
     * Zero-allocation client hot path using primitive scalar arguments.
     *
     * @return {@code true} if the observation was valid and produced a prediction; {@code false} if rejected
     */
    public boolean observeAndPredict(
            double frameTimeMs,
            double frameEwmaMs,
            double frameSpreadMs,
            double chunkActivity,
            double entityPressure,
            double particlePressure,
            boolean guiOpen,
            double heapPressure,
            double gcPauseMs,
            boolean shaderActive,
            double serverTickRatio,
            CamlPrediction out
    ) {
        scratchInput.setClientFeatures(
                frameTimeMs,
                frameEwmaMs,
                frameSpreadMs,
                chunkActivity,
                entityPressure,
                particlePressure,
                guiOpen,
                heapPressure,
                gcPauseMs,
                shaderActive,
                serverTickRatio
        );
        return observeAndPredict(scratchInput, out);
    }

    /**
     * Window-level prediction path for aggregated multi-second windows (e.g., 60+ samples).
     * Unlike single-frame {@link #observeAndPredict}, an exogenous workload shift observed over
     * a full aggregated window represents sustained regime change (not a 1-frame GC stall), so
     * it unlocks the normalizer immediately instead of waiting 3 full windows (18-45s at 4-18 FPS).
     */
    public boolean observeWindowAndPredict(
            double frameTimeMs,
            double frameEwmaMs,
            double frameSpreadMs,
            double chunkActivity,
            double entityPressure,
            double particlePressure,
            boolean guiOpen,
            double heapPressure,
            double gcPauseMs,
            boolean shaderActive,
            double serverTickRatio,
            CamlPrediction out
    ) {
        scratchInput.setClientFeatures(
                frameTimeMs,
                frameEwmaMs,
                frameSpreadMs,
                chunkActivity,
                entityPressure,
                particlePressure,
                guiOpen,
                heapPressure,
                gcPauseMs,
                shaderActive,
                serverTickRatio
        );
        return observeAndPredictInternal(scratchInput, out, true);
    }

    /**
     * Zero-allocation client hot path operating on a pre-allocated {@link FeatureVector}.
     */
    public boolean observeAndPredict(FeatureVector input, CamlPrediction out) {
        return observeAndPredictInternal(input, out, false);
    }

    private boolean observeAndPredictInternal(FeatureVector input, CamlPrediction out, boolean windowAggregated) {
        if (out == null) {
            throw new IllegalArgumentException("out prediction holder must not be null");
        }
        if (input == null || input.size() < FeatureVector.CLIENT_FEATURE_COUNT || !input.isFinite()) {
            out.resetInvalid();
            return false;
        }

        double[] raw = input.rawArray();
        double frameTimeMs = raw[FeatureVector.IDX_FRAME_TIME_MS];
        double frameEwmaMs = raw[FeatureVector.IDX_FRAME_EWMA_MS];

        observationCount++;
        strideCounter++;
        boolean shouldUpdate = (strideCounter >= updateStride);

        boolean normalizedOk = normalizer.normalize(raw, curNormalized, shouldUpdate);
        if (!normalizedOk) {
            out.resetInvalid();
            return false;
        }

        if (shouldUpdate) {
            strideCounter = 0L;
        }

        boolean outlier = normalizer.isLastOutlier();
        double rmsZ = normalizer.getLastRmsZ();

        double baselineEwma = frameEwmaMs > 0.0 ? frameEwmaMs : (lastEwmaBaselineMs > 0.0 ? lastEwmaBaselineMs : frameTimeMs);
        boolean frameSettled = Math.abs(frameTimeMs - baselineEwma) <= Math.max(8.0, baselineEwma * 0.50);
        boolean exogenousWorkloadShift = raw[FeatureVector.IDX_ENTITY_PRESSURE] >= 0.5
                || raw[FeatureVector.IDX_PARTICLE_PRESSURE] >= 0.5
                || raw[FeatureVector.IDX_SHADER_ACTIVE] >= 0.5;
        if (outlier) {
            if (frameSettled) {
                consecutiveSettledOutliers++;
            } else {
                consecutiveSettledOutliers = 0;
            }
            if (exogenousWorkloadShift) {
                consecutiveWorkloadOutliers++;
            } else {
                consecutiveWorkloadOutliers = 0;
            }
            if (consecutiveSettledOutliers >= 3
                    || consecutiveWorkloadOutliers >= 3
                    || (windowAggregated && exogenousWorkloadShift)) {
                // Exogenous feature regime shifted (e.g. persistent high entity count / TNT chaos
                // or active shader toggle) even if frame times are actively oscillating:
                // re-center normalizer so outlier veto does not lock out advisories.
                normalizer.softReset();
                normalizer.normalize(raw, curNormalized, true);
                outlier = false;
                rmsZ = Math.min(normalizer.getLastRmsZ(), 1.5);
                consecutiveSettledOutliers = 0;
                consecutiveWorkloadOutliers = 0;
            }
        } else {
            consecutiveSettledOutliers = 0;
            consecutiveWorkloadOutliers = 0;
        }

        // Leak-free 1-step-ahead update: pair previous features (t-1) with observed frame time (t)
        if (hasPendingSample && shouldUpdate) {
            predictor.update(prevNormalized, frameTimeMs);
        }

        // Update frame ring buffer for stability/overload tracking
        recordFrameHistory(frameTimeMs);
        lastRawFrameMs = frameTimeMs;
        lastEwmaBaselineMs = baselineEwma;

        // Predict next frame time from current normalized features
        double predictedMs = predictor.predict(curNormalized, baselineEwma);
        double pressureRatio = predictedMs / targetBudgetMs;
        double deltaTrendMs = predictedMs - baselineEwma;

        boolean inWarmup = !normalizer.isWarmupComplete() || !predictor.isWarmupComplete();
        double confidence = predictor.computeConfidence(rmsZ, outlier);

        // Overload / spike detection
        if (frameTimeMs >= targetBudgetMs * 0.95) {
            consecutiveOverloadFrames++;
        } else {
            consecutiveOverloadFrames = 0;
        }
        boolean sustainedOverload = consecutiveOverloadFrames >= SUSTAINED_OVERLOAD_FRAMES;
        boolean transientSpike = !sustainedOverload
                && (outlier || (frameTimeMs - baselineEwma) > Math.max(8.0, baselineEwma * 0.65));

        // Optional pseudo-label distillation (disabled by default to keep online weights unpolluted)
        if (autoPseudoLabelClassifier && shouldUpdate && !outlier) {
            onlineClassifier.trainPseudoLabel(input, curNormalized, targetBudgetMs, heuristicClassifier);
        }

        // Classification: learned model after warmup, deterministic heuristic fallback otherwise
        WorkloadCategory category;
        double catConf;
        if (useLearnedClassifier && onlineClassifier.isWarmupComplete()) {
            category = onlineClassifier.classify(input, curNormalized, targetBudgetMs, classProbs);
            catConf = onlineClassifier.getLastConfidence();
            if (category == WorkloadCategory.UNKNOWN) {
                category = heuristicClassifier.classify(input, curNormalized, targetBudgetMs, classProbs);
                catConf = heuristicClassifier.getLastConfidence();
            }
        } else {
            category = heuristicClassifier.classify(input, curNormalized, targetBudgetMs, classProbs);
            catConf = heuristicClassifier.getLastConfidence();
        }

        // Persist current normalized vector for next step's leak-free update
        System.arraycopy(curNormalized, 0, prevNormalized, 0, FeatureVector.CLIENT_FEATURE_COUNT);
        hasPendingSample = true;

        out.fill(
                predictedMs,
                pressureRatio,
                deltaTrendMs,
                confidence,
                category,
                catConf,
                inWarmup,
                outlier,
                true,
                sustainedOverload,
                transientSpike
        );
        lastPrediction.copyFrom(out);
        return true;
    }

    /**
     * Pure inference without mutating model weights, normalizer stats, or history buffers.
     */
    public boolean predictOnly(FeatureVector input, CamlPrediction out) {
        if (out == null) {
            throw new IllegalArgumentException("out prediction holder must not be null");
        }
        if (input == null || input.size() < FeatureVector.CLIENT_FEATURE_COUNT || !input.isFinite()) {
            out.resetInvalid();
            return false;
        }
        double[] raw = input.rawArray();
        if (!normalizer.isValidInput(raw)) {
            out.resetInvalid();
            return false;
        }

        // Compute z-scores without updating running stats
        double sumSqZ = 0.0;
        boolean outlier = false;
        boolean warm = normalizer.isWarmupComplete();
        double clipZ = normalizer.getClipZ();
        for (int i = 0; i < FeatureVector.CLIENT_FEATURE_COUNT; i++) {
            double z = normalizer.getCount() == 0L
                    ? 0.0
                    : (raw[i] - normalizer.getMean(i)) / normalizer.getStd(i);
            if (!Double.isFinite(z)) {
                z = 0.0;
            }
            if (warm && Math.abs(z) > clipZ) {
                outlier = true;
            }
            curNormalized[i] = Math.max(-clipZ, Math.min(clipZ, z));
            sumSqZ += z * z;
        }
        double rmsZ = Math.min(Math.sqrt(sumSqZ / FeatureVector.CLIENT_FEATURE_COUNT), clipZ * 2.0);
        double baseline = raw[FeatureVector.IDX_FRAME_EWMA_MS] > 0.0
                ? raw[FeatureVector.IDX_FRAME_EWMA_MS]
                : (lastEwmaBaselineMs > 0.0 ? lastEwmaBaselineMs : raw[FeatureVector.IDX_FRAME_TIME_MS]);

        double predictedMs = predictor.predict(curNormalized, baseline);
        double pressureRatio = predictedMs / targetBudgetMs;
        double deltaTrendMs = predictedMs - baseline;
        boolean inWarmup = !warm || !predictor.isWarmupComplete();
        double confidence = predictor.computeConfidence(rmsZ, outlier);

        WorkloadCategory category;
        double catConf;
        if (useLearnedClassifier && onlineClassifier.isWarmupComplete()) {
            category = onlineClassifier.classify(input, curNormalized, targetBudgetMs, classProbs);
            catConf = onlineClassifier.getLastConfidence();
        } else {
            category = heuristicClassifier.classify(input, curNormalized, targetBudgetMs, classProbs);
            catConf = heuristicClassifier.getLastConfidence();
        }

        out.fill(
                predictedMs,
                pressureRatio,
                deltaTrendMs,
                confidence,
                category,
                catConf,
                inWarmup,
                outlier,
                true,
                consecutiveOverloadFrames >= SUSTAINED_OVERLOAD_FRAMES,
                outlier
        );
        return true;
    }

    /**
     * Supervised online training hook for the learned {@link OnlineWorkloadClassifier}.
     */
    public boolean trainWorkloadLabel(FeatureVector input, WorkloadCategory label) {
        if (input == null || input.size() < FeatureVector.CLIENT_FEATURE_COUNT || !input.isFinite()) {
            return false;
        }
        if (!normalizer.normalize(input.rawArray(), curNormalized, false)) {
            return false;
        }
        return onlineClassifier.train(curNormalized, label);
    }

    /**
     * Handles lifecycle transitions cleanly to prevent cross-world, cross-session,
     * or cross-shader contamination.
     */
    public void onLifecycleEvent(CamlLifecycleEvent event) {
        if (event == null) {
            return;
        }
        switch (event) {
            case STARTUP:
            case RESET:
            case WORLD_EXIT:
            case SERVER_STOP:
                fullReset();
                break;
            case WORLD_ENTER:
            case SERVER_START:
                clearPendingSequence();
                normalizer.softReset();
                predictor.softReset();
                onlineClassifier.softReset();
                consecutiveOverloadFrames = 0;
                break;
            case DIMENSION_CHANGE:
            case RESOURCE_RELOAD:
            case SHADER_CHANGE:
                clearPendingSequence();
                normalizer.softReset();
                predictor.softReset();
                consecutiveOverloadFrames = 0;
                break;
        }
    }

    private void fullReset() {
        normalizer.reset();
        predictor.reset();
        heuristicClassifier.reset();
        onlineClassifier.reset();
        scratchInput.clear();
        Arrays.fill(curNormalized, 0.0);
        Arrays.fill(prevNormalized, 0.0);
        Arrays.fill(classProbs, 0.0);
        Arrays.fill(frameHistory, 0.0);
        lastPrediction.resetInvalid();
        observationCount = 0L;
        strideCounter = 0L;
        historyIndex = 0;
        historyCount = 0;
        consecutiveOverloadFrames = 0;
        consecutiveSettledOutliers = 0;
        consecutiveWorkloadOutliers = 0;
        hasPendingSample = false;
        lastEwmaBaselineMs = 0.0;
        lastRawFrameMs = 0.0;
    }

    private void clearPendingSequence() {
        Arrays.fill(prevNormalized, 0.0);
        hasPendingSample = false;
        strideCounter = 0L;
        Arrays.fill(frameHistory, 0.0);
        historyIndex = 0;
        historyCount = 0;
        consecutiveOverloadFrames = 0;
        consecutiveSettledOutliers = 0;
        consecutiveWorkloadOutliers = 0;
        lastEwmaBaselineMs = 0.0;
        lastPrediction.resetInvalid();
    }

    private void recordFrameHistory(double frameTimeMs) {
        frameHistory[historyIndex] = frameTimeMs;
        historyIndex = (historyIndex + 1) % FRAME_HISTORY_CAPACITY;
        if (historyCount < FRAME_HISTORY_CAPACITY) {
            historyCount++;
        }
    }

    /**
     * Fills a reusable {@link CamlStats} snapshot with zero allocations.
     */
    public void fillStats(CamlStats out) {
        if (out == null) {
            throw new IllegalArgumentException("out stats holder must not be null");
        }
        out.fill(
                observationCount,
                predictor.getUpdateCount(),
                normalizer.getRejectedCount(),
                normalizer.getOutlierCount(),
                isWarmupComplete(),
                predictor.getEwmaMae(),
                predictor.getEwmaRmse(),
                predictor.getEwmaBias(),
                predictor.getWeightNorm(),
                lastRawFrameMs,
                predictor.getLastPredicted(),
                estimatedMemoryBytes()
        );
    }

    public long getObservationCount() {
        return observationCount;
    }

    public long getUpdateCount() {
        return predictor.getUpdateCount();
    }

    public long getRejectedCount() {
        return normalizer.getRejectedCount();
    }

    public long getOutlierCount() {
        return normalizer.getOutlierCount();
    }

    public boolean isWarmupComplete() {
        return normalizer.isWarmupComplete() && predictor.isWarmupComplete();
    }

    public double getEwmaMae() {
        return predictor.getEwmaMae();
    }

    public double getEwmaRmse() {
        return predictor.getEwmaRmse();
    }

    public double getEwmaBias() {
        return predictor.getEwmaBias();
    }

    public int getUpdateStride() {
        return updateStride;
    }

    public void setUpdateStride(int updateStride) {
        if (updateStride < 1) {
            throw new IllegalArgumentException("updateStride must be >= 1");
        }
        this.updateStride = updateStride;
    }

    public double getTargetBudgetMs() {
        return targetBudgetMs;
    }

    public void setTargetBudgetMs(double targetBudgetMs) {
        if (!(targetBudgetMs > 0.0) || !Double.isFinite(targetBudgetMs)) {
            throw new IllegalArgumentException("targetBudgetMs must be finite and > 0");
        }
        this.targetBudgetMs = targetBudgetMs;
    }

    public boolean isUseLearnedClassifier() {
        return useLearnedClassifier;
    }

    public void setUseLearnedClassifier(boolean useLearnedClassifier) {
        this.useLearnedClassifier = useLearnedClassifier;
    }

    public boolean isAutoPseudoLabelClassifier() {
        return autoPseudoLabelClassifier;
    }

    public void setAutoPseudoLabelClassifier(boolean autoPseudoLabelClassifier) {
        this.autoPseudoLabelClassifier = autoPseudoLabelClassifier;
    }

    public FeatureNormalizer getNormalizer() {
        return normalizer;
    }

    public OnlineRidgePredictor getPredictor() {
        return predictor;
    }

    public HeuristicWorkloadClassifier getHeuristicClassifier() {
        return heuristicClassifier;
    }

    public OnlineWorkloadClassifier getOnlineClassifier() {
        return onlineClassifier;
    }

    public void copyLastPrediction(CamlPrediction out) {
        if (out != null) {
            out.copyFrom(lastPrediction);
        }
    }

    public long estimatedMemoryBytes() {
        long self = 160L; // object header + refs + primitive fields
        long arrays = (16L + (long) curNormalized.length * 8L)
                + (16L + (long) prevNormalized.length * 8L)
                + (16L + (long) classProbs.length * 8L)
                + (16L + (long) frameHistory.length * 8L);
        return self
                + arrays
                + normalizer.estimatedMemoryBytes()
                + predictor.estimatedMemoryBytes()
                + heuristicClassifier.estimatedMemoryBytes()
                + onlineClassifier.estimatedMemoryBytes()
                + scratchInput.estimatedMemoryBytes()
                + lastPrediction.estimatedMemoryBytes();
    }
}
