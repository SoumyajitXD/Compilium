package com.soumyajit.compilium.ml;

import java.util.Arrays;

/**
 * Strictly isolated server-side CAML tick-pressure predictor.
 * Shares zero mutable state with {@link CamlEngine}, has zero client/rendering imports,
 * and distinguishes sustained overload from transient tick spikes.
 */
public final class ServerCamlPredictor {
    public static final double DEFAULT_TICK_BUDGET_MS = 50.0;
    public static final double DEFAULT_OVERLOAD_RATIO = 0.90;
    public static final int TICK_HISTORY_CAPACITY = 20;
    public static final int DEFAULT_SUSTAINED_CONSECUTIVE_TICKS = 10;
    public static final int DEFAULT_SUSTAINED_WINDOW_COUNT = 12; // >= 60% of 20-tick window

    private final FeatureNormalizer normalizer;
    private final OnlineRidgePredictor predictor;

    // Fixed reusable buffers (zero steady-state allocation)
    private final FeatureVector scratchInput;
    private final double[] curNormalized;
    private final double[] prevNormalized;
    private final double[] tickHistory;
    private final boolean[] overloadHistory;

    private double targetTickBudgetMs;
    private double overloadRatio;
    private int updateStride;

    private long observationCount;
    private long strideCounter;
    private int historyIndex;
    private int historyCount;
    private int windowOverloadCount;
    private int consecutiveOverloadTicks;
    private boolean sustainedOverload;
    private boolean hasPendingSample;
    private double lastTickEwmaMs;
    private double lastRawTickMs;

    public ServerCamlPredictor() {
        this(DEFAULT_TICK_BUDGET_MS, DEFAULT_OVERLOAD_RATIO, 1);
    }

    public ServerCamlPredictor(double targetTickBudgetMs, double overloadRatio, int updateStride) {
        if (!(targetTickBudgetMs > 0.0) || !Double.isFinite(targetTickBudgetMs)) {
            throw new IllegalArgumentException("targetTickBudgetMs must be finite and > 0");
        }
        if (!(overloadRatio > 0.0 && overloadRatio <= 2.0) || !Double.isFinite(overloadRatio)) {
            throw new IllegalArgumentException("overloadRatio must be in (0, 2]");
        }
        if (updateStride < 1) {
            throw new IllegalArgumentException("updateStride must be >= 1");
        }

        this.normalizer = FeatureNormalizer.createServerNormalizer();
        this.predictor = new OnlineRidgePredictor(
                FeatureVector.SERVER_FEATURE_COUNT,
                0.20,
                0.08,
                1e-3,
                25.0,
                30.0,
                0.08,
                12,
                0.1,
                2000.0
        );

        this.scratchInput = FeatureVector.forServer();
        this.curNormalized = new double[FeatureVector.SERVER_FEATURE_COUNT];
        this.prevNormalized = new double[FeatureVector.SERVER_FEATURE_COUNT];
        this.tickHistory = new double[TICK_HISTORY_CAPACITY];
        this.overloadHistory = new boolean[TICK_HISTORY_CAPACITY];

        this.targetTickBudgetMs = targetTickBudgetMs;
        this.overloadRatio = overloadRatio;
        this.updateStride = updateStride;
    }

    /**
     * Zero-allocation server tick observation & prediction hot path.
     */
    public boolean observeAndPredictTick(
            double tickTimeMs,
            double tickEwmaMs,
            double tickSpreadMs,
            double entityPressure,
            double chunkPressure,
            double heapPressure,
            CamlPrediction out
    ) {
        if (out == null) {
            throw new IllegalArgumentException("out prediction holder must not be null");
        }
        scratchInput.setServerFeatures(
                tickTimeMs,
                tickEwmaMs,
                tickSpreadMs,
                entityPressure,
                chunkPressure,
                heapPressure
        );
        if (!scratchInput.isFinite()) {
            out.resetInvalid();
            return false;
        }

        observationCount++;
        strideCounter++;
        boolean shouldUpdate = strideCounter >= updateStride;

        if (!normalizer.normalize(scratchInput.rawArray(), curNormalized, shouldUpdate)) {
            out.resetInvalid();
            return false;
        }
        if (shouldUpdate) {
            strideCounter = 0L;
        }

        boolean outlier = normalizer.isLastOutlier();
        double rmsZ = normalizer.getLastRmsZ();

        // Leak-free 1-step-ahead update
        if (hasPendingSample && shouldUpdate) {
            predictor.update(prevNormalized, tickTimeMs);
        }

        double baselineEwma = tickEwmaMs > 0.0 ? tickEwmaMs : (lastTickEwmaMs > 0.0 ? lastTickEwmaMs : tickTimeMs);
        lastTickEwmaMs = baselineEwma;
        lastRawTickMs = tickTimeMs;

        // Track sustained vs transient overload across fixed 20-tick rolling window
        double overloadThresholdMs = targetTickBudgetMs * overloadRatio;
        boolean overloadedTick = tickTimeMs >= overloadThresholdMs;
        recordTickHistory(tickTimeMs, overloadedTick);

        if (overloadedTick) {
            consecutiveOverloadTicks++;
        } else {
            consecutiveOverloadTicks = 0;
        }
        sustainedOverload = consecutiveOverloadTicks >= DEFAULT_SUSTAINED_CONSECUTIVE_TICKS
                || (historyCount >= TICK_HISTORY_CAPACITY && windowOverloadCount >= DEFAULT_SUSTAINED_WINDOW_COUNT);
        boolean transientSpike = !sustainedOverload
                && (overloadedTick || outlier || (tickTimeMs - baselineEwma) > Math.max(15.0, baselineEwma * 0.50));

        double ridgePredictedMs = predictor.predict(curNormalized, baselineEwma);
        double predictedTickMs = calibratePrediction(ridgePredictedMs, baselineEwma, predictor.getEwmaRmse(), sustainedOverload);
        double pressureRatio = predictedTickMs / targetTickBudgetMs;
        double deltaTrendMs = predictedTickMs - baselineEwma;

        boolean inWarmup = !normalizer.isWarmupComplete() || !predictor.isWarmupComplete();
        boolean isolatedTransientSpike = transientSpike
                && !sustainedOverload
                && consecutiveOverloadTicks < 3
                && windowOverloadCount < 4;
        double confidence = predictor.computeConfidence(rmsZ, outlier);
        if (!inWarmup && sustainedOverload && predictedTickMs >= targetTickBudgetMs * overloadRatio) {
            // Avoid collapsing confidence to 0.00-0.12 solely due to OOD z-scores during sustained overload
            // when the calibrated baseline-anchored prediction accurately tracks the active overload regime.
            double trackingError = Math.abs(predictedTickMs - baselineEwma) / Math.max(10.0, baselineEwma);
            double regimeConf = Math.max(0.40, Math.min(0.85, 0.85 - trackingError * 0.50));
            confidence = Math.max(confidence, regimeConf);
        } else if (isolatedTransientSpike && predictor.getUpdateCount() >= 2L) {
            // Single-tick portal/chunk/save spikes inflate OOD z-scores and can momentarily pull EWMA
            // above the overload threshold. Keep confidence calibrated in [0.35, 0.65] rather than
            // collapsing to 0.00 (including right after a dimension-change soft reset).
            double trackingError = Math.abs(predictedTickMs - baselineEwma) / Math.max(10.0, baselineEwma);
            double spikeConf = Math.max(0.35, Math.min(0.65, 0.65 - trackingError * 0.50));
            confidence = Math.max(confidence, spikeConf);
        }

        WorkloadCategory category;
        double catConf;
        if (heapPressure >= 0.85) {
            category = WorkloadCategory.MEMORY_PRESSURE;
            catConf = 0.85;
        } else if (sustainedOverload || (!isolatedTransientSpike && pressureRatio >= 0.95 && baselineEwma >= 30.0)) {
            category = WorkloadCategory.SERVER_TICK_BOUND;
            catConf = Math.max(0.65, Math.min(0.95, 0.65 + (pressureRatio - 0.85) * 0.6));
        } else if (transientSpike && (chunkPressure >= 0.50 || overloadedTick)) {
            category = WorkloadCategory.TRANSIENT_LOADING;
            catConf = 0.72;
        } else if (entityPressure >= 0.65 && pressureRatio >= 0.75) {
            category = WorkloadCategory.ENTITY_HEAVY;
            catConf = 0.72;
        } else {
            category = WorkloadCategory.STABLE;
            catConf = Math.max(0.60, Math.min(0.92, 0.60 + Math.max(0.0, 1.0 - pressureRatio) * 0.5));
        }

        System.arraycopy(curNormalized, 0, prevNormalized, 0, FeatureVector.SERVER_FEATURE_COUNT);
        hasPendingSample = true;

        out.fill(
                predictedTickMs,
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
        return true;
    }

    /**
     * Pure inference without mutating server predictor state.
     */
    public boolean predictTickOnly(
            double tickTimeMs,
            double tickEwmaMs,
            double tickSpreadMs,
            double entityPressure,
            double chunkPressure,
            double heapPressure,
            CamlPrediction out
    ) {
        if (out == null) {
            throw new IllegalArgumentException("out prediction holder must not be null");
        }
        scratchInput.setServerFeatures(
                tickTimeMs,
                tickEwmaMs,
                tickSpreadMs,
                entityPressure,
                chunkPressure,
                heapPressure
        );
        if (!scratchInput.isFinite() || !normalizer.isValidInput(scratchInput.rawArray())) {
            out.resetInvalid();
            return false;
        }

        double[] raw = scratchInput.rawArray();
        double sumSqZ = 0.0;
        boolean outlier = false;
        boolean warm = normalizer.isWarmupComplete();
        double clipZ = normalizer.getClipZ();
        for (int i = 0; i < FeatureVector.SERVER_FEATURE_COUNT; i++) {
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
        double rmsZ = Math.min(Math.sqrt(sumSqZ / FeatureVector.SERVER_FEATURE_COUNT), clipZ * 2.0);
        double baseline = tickEwmaMs > 0.0 ? tickEwmaMs : (lastTickEwmaMs > 0.0 ? lastTickEwmaMs : tickTimeMs);
        double ridgePredictedMs = predictor.predict(curNormalized, baseline);
        double predictedMs = calibratePrediction(ridgePredictedMs, baseline, predictor.getEwmaRmse(), sustainedOverload);
        double ratio = predictedMs / targetTickBudgetMs;
        double conf = predictor.computeConfidence(rmsZ, outlier);

        boolean isolatedTransientSpike = outlier
                && !sustainedOverload
                && consecutiveOverloadTicks < 3
                && windowOverloadCount < 4;
        if (isolatedTransientSpike && predictor.getUpdateCount() >= 2L) {
            double trackingError = Math.abs(predictedMs - baseline) / Math.max(10.0, baseline);
            double spikeConf = Math.max(0.35, Math.min(0.65, 0.65 - trackingError * 0.50));
            conf = Math.max(conf, spikeConf);
        }

        WorkloadCategory cat = heapPressure >= 0.85
                ? WorkloadCategory.MEMORY_PRESSURE
                : (sustainedOverload || (!isolatedTransientSpike && ratio >= 0.95 && baseline >= 30.0)
                    ? WorkloadCategory.SERVER_TICK_BOUND
                    : (isolatedTransientSpike ? WorkloadCategory.TRANSIENT_LOADING : WorkloadCategory.STABLE));

        out.fill(
                predictedMs,
                ratio,
                predictedMs - baseline,
                conf,
                cat,
                0.70,
                !warm || !predictor.isWarmupComplete(),
                outlier,
                true,
                sustainedOverload,
                outlier && !sustainedOverload
        );
        return true;
    }

    public void onLifecycleEvent(CamlLifecycleEvent event) {
        if (event == null) {
            return;
        }
        switch (event) {
            case SERVER_START:
            case SERVER_STOP:
            case STARTUP:
            case RESET:
            case WORLD_EXIT:
                fullReset();
                break;
            case WORLD_ENTER:
            case DIMENSION_CHANGE:
                Arrays.fill(prevNormalized, 0.0);
                hasPendingSample = false;
                normalizer.softReset();
                predictor.softReset();
                consecutiveOverloadTicks = 0;
                break;
            default:
                break;
        }
    }

    private void fullReset() {
        normalizer.reset();
        predictor.reset();
        scratchInput.clear();
        Arrays.fill(curNormalized, 0.0);
        Arrays.fill(prevNormalized, 0.0);
        Arrays.fill(tickHistory, 0.0);
        Arrays.fill(overloadHistory, false);
        observationCount = 0L;
        strideCounter = 0L;
        historyIndex = 0;
        historyCount = 0;
        windowOverloadCount = 0;
        consecutiveOverloadTicks = 0;
        sustainedOverload = false;
        hasPendingSample = false;
        lastTickEwmaMs = 0.0;
        lastRawTickMs = 0.0;
    }

    /**
     * Prevents severe Huber-lag underprediction during sharp overload regime jumps by blending
     * toward the observed EWMA baseline when the ridge prediction diverges significantly.
     */
    static double calibratePrediction(double ridgePredictedMs, double baselineEwmaMs, double ewmaRmse, boolean sustainedOverload) {
        if (!Double.isFinite(baselineEwmaMs) || baselineEwmaMs <= 0.0) {
            return Math.max(0.1, Math.min(2000.0, ridgePredictedMs));
        }
        if (!Double.isFinite(ridgePredictedMs) || ridgePredictedMs <= 0.0) {
            return Math.max(0.1, Math.min(2000.0, baselineEwmaMs));
        }
        double drift = Math.abs(ridgePredictedMs - baselineEwmaMs);
        double driftThreshold = Math.max(8.0, baselineEwmaMs * 0.30);
        boolean highResidual = Double.isFinite(ewmaRmse) && ewmaRmse > Math.max(10.0, baselineEwmaMs * 0.35);
        double blended = ridgePredictedMs;
        if (sustainedOverload || drift > driftThreshold || highResidual) {
            double anchorWeight = Math.max(0.45, Math.min(0.85, drift / Math.max(12.0, baselineEwmaMs * 0.75)));
            blended = (1.0 - anchorWeight) * ridgePredictedMs + anchorWeight * baselineEwmaMs;
        }
        return Math.max(0.1, Math.min(2000.0, blended));
    }

    private void recordTickHistory(double tickTimeMs, boolean overloaded) {
        if (historyCount == TICK_HISTORY_CAPACITY && overloadHistory[historyIndex]) {
            windowOverloadCount--;
        }
        tickHistory[historyIndex] = tickTimeMs;
        overloadHistory[historyIndex] = overloaded;
        if (overloaded) {
            windowOverloadCount++;
        }
        historyIndex = (historyIndex + 1) % TICK_HISTORY_CAPACITY;
        if (historyCount < TICK_HISTORY_CAPACITY) {
            historyCount++;
        }
    }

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
                lastRawTickMs,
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

    public boolean isSustainedOverload() {
        return sustainedOverload;
    }

    public int getConsecutiveOverloadTicks() {
        return consecutiveOverloadTicks;
    }

    public int getWindowOverloadCount() {
        return windowOverloadCount;
    }

    public double getTargetTickBudgetMs() {
        return targetTickBudgetMs;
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

    public long estimatedMemoryBytes() {
        long self = 128L;
        long arrays = (16L + (long) curNormalized.length * 8L)
                + (16L + (long) prevNormalized.length * 8L)
                + (16L + (long) tickHistory.length * 8L)
                + (16L + (long) overloadHistory.length);
        return self
                + arrays
                + normalizer.estimatedMemoryBytes()
                + predictor.estimatedMemoryBytes()
                + scratchInput.estimatedMemoryBytes();
    }
}
