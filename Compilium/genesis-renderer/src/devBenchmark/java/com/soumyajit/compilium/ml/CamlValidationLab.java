package com.soumyajit.compilium.ml;

import com.sun.management.ThreadMXBean;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Random;

/**
 * Reproducible synthetic benchmark & validation lab for CAML.
 * Evaluates OnlineRidgePredictor vs Naive vs EWMA across 9 scenarios,
 * honestly compares OnlineWorkloadClassifier vs HeuristicWorkloadClassifier
 * (prequential accuracy, macro-F1, ns/op), and reports memory + allocation cost.
 */
public final class CamlValidationLab {
    private static final int STEPS = 600;
    private static final double EWMA_ALPHA = 0.15;
    private static final double CONVERGENCE_TOL_FACTOR = 1.25;

    private CamlValidationLab() {
    }

    private static final class ErrorAccumulator {
        final String name;
        double sumAbs;
        double sumSq;
        double maxErr;
        int count;
        int convergenceStep = -1;
        int consecGood;

        ErrorAccumulator(String name) {
            this.name = name;
        }

        void record(int step, double predicted, double actual, double convergenceTol) {
            double err = Math.abs(predicted - actual);
            sumAbs += err;
            sumSq += err * err;
            if (err > maxErr) {
                maxErr = err;
            }
            count++;
            if (convergenceStep < 0) {
                if (err <= convergenceTol) {
                    consecGood++;
                    if (consecGood >= 10) {
                        convergenceStep = step;
                    }
                } else {
                    consecGood = 0;
                }
            }
        }

        double mae() {
            return count == 0 ? 0.0 : sumAbs / count;
        }

        double rmse() {
            return count == 0 ? 0.0 : Math.sqrt(sumSq / count);
        }
    }

    private static final class ClassificationMetrics {
        final String name;
        final int[] tp = new int[WorkloadCategory.COUNT];
        final int[] fp = new int[WorkloadCategory.COUNT];
        final int[] fn = new int[WorkloadCategory.COUNT];
        int total;
        int correct;
        long totalNanos;

        ClassificationMetrics(String name) {
            this.name = name;
        }

        void record(WorkloadCategory predicted, WorkloadCategory actual, long elapsedNanos) {
            total++;
            totalNanos += elapsedNanos;
            int p = predicted.ordinal();
            int a = actual.ordinal();
            if (p == a) {
                correct++;
                tp[a]++;
            } else {
                fp[p]++;
                fn[a]++;
            }
        }

        double accuracy() {
            return total == 0 ? 0.0 : (double) correct / total;
        }

        double macroF1() {
            double sumF1 = 0.0;
            int present = 0;
            for (int k = 0; k < WorkloadCategory.COUNT; k++) {
                int support = tp[k] + fn[k];
                if (support == 0) {
                    continue;
                }
                present++;
                double denom = 2.0 * tp[k] + fp[k] + fn[k];
                sumF1 += denom == 0.0 ? 0.0 : (2.0 * tp[k]) / denom;
            }
            return present == 0 ? 0.0 : sumF1 / present;
        }

        double nsPerOp() {
            return total == 0 ? 0.0 : (double) totalNanos / total;
        }
    }

    public static void main(String[] args) {
        System.out.println("=== CAML Validation Lab (Pure Java 17, Deterministic Seed) ===");
        System.out.println();

        CamlEngine sampleClient = new CamlEngine();
        ServerCamlPredictor sampleServer = new ServerCamlPredictor();
        System.out.printf("Memory Footprint: CamlEngine = %d bytes (%.2f KiB), ServerCamlPredictor = %d bytes (%.2f KiB)%n",
                sampleClient.estimatedMemoryBytes(), sampleClient.estimatedMemoryBytes() / 1024.0,
                sampleServer.estimatedMemoryBytes(), sampleServer.estimatedMemoryBytes() / 1024.0);
        System.out.println();

        System.out.println("--- Regression Scenarios (1-step-ahead, leak-free, 600 steps each) ---");
        System.out.printf("%-34s | %-18s | %-7s | %-7s | %-8s | %-5s%n",
                "Scenario", "Model", "MAE", "RMSE", "MaxErr", "Conv");
        System.out.println("-".repeat(94));

        runClientScenario("1. Stable frame times", 1, 1.0);
        runClientScenario("2. Gradually increasing render", 2, 1.5);
        runClientScenario("3. Sudden workload spikes", 3, 2.0);
        runClientScenario("4. Chunk-loading bursts", 4, 2.5);
        runClientScenario("5. Periodic stuttering", 5, 3.0);
        runClientScenario("6. Noisy / misleading obs", 6, 4.0);
        runClientScenario("7. Repeated workload patterns", 7, 2.5);
        runServerScenario("8. Server tick pressure", 4.0);
        runClientScenario("9. Cold-start conditions", 9, 1.5);

        System.out.println();
        System.out.println("--- Workload Classifier Comparison (Prequential: predict BEFORE train) ---");
        runClassifierComparison("A. Threshold-aligned synthetic", false, 1500, 101L);
        runClassifierComparison("B. Non-axis-aligned / coupled", true, 1500, 202L);

        System.out.println();
        System.out.println("--- Micro-Benchmark Latency & Steady-State Allocation ---");
        runPerformanceBenchmarks();
    }

    private static void runClientScenario(String label, int scenarioId, double convTol) {
        Random rng = new Random(1000L + scenarioId * 37L);
        CamlEngine engine = new CamlEngine();
        CamlPrediction pred = new CamlPrediction();

        ErrorAccumulator accCaml = new ErrorAccumulator("CAML OnlineRidge");
        ErrorAccumulator accNaive = new ErrorAccumulator("Naive (last)");
        ErrorAccumulator accEwma = new ErrorAccumulator("EWMA (a=0.15)");

        double prevFrame = 16.0;
        double ewma = 16.0;
        boolean hasPrev = false;
        double pendingCaml = 16.0;
        double pendingNaive = 16.0;
        double pendingEwma = 16.0;

        int startStep = (scenarioId == 9) ? 0 : 20; // Scenario 9 explicitly scores cold start

        for (int t = 0; t < STEPS; t++) {
            double chunk = 0.08;
            double entity = 0.18;
            double particle = 0.06;
            boolean gui = false;
            double heap = 0.45;
            double gc = 0.0;
            boolean shader = false;
            double srvRatio = 0.25;
            double trueFrame;

            switch (scenarioId) {
                case 1 -> { // Stable frame times
                    trueFrame = 14.5 + rng.nextGaussian() * 0.35;
                }
                case 2 -> { // Gradually increasing rendering pressure
                    double ramp = t / (double) STEPS;
                    entity = 0.15 + 0.65 * ramp;
                    particle = 0.05 + 0.45 * ramp;
                    shader = ramp > 0.35;
                    trueFrame = 12.0 + 18.0 * ramp + 4.0 * entity + (shader ? 3.5 : 0.0) + rng.nextGaussian() * 0.5;
                }
                case 3 -> { // Sudden workload spikes
                    boolean spike = (t == 120 || t == 260 || t == 410 || t == 520);
                    trueFrame = (spike ? 85.0 : 15.0) + rng.nextGaussian() * 0.4;
                    gc = spike ? 40.0 : 0.0;
                }
                case 4 -> { // Chunk-loading bursts
                    boolean burst = (t % 90 >= 40 && t % 90 < 55);
                    chunk = burst ? (0.8 + rng.nextDouble() * 0.4) : 0.08;
                    trueFrame = 13.5 + (burst ? 16.0 * chunk : 0.0) + rng.nextGaussian() * 0.6;
                }
                case 5 -> { // Periodic stuttering
                    boolean stutter = (t % 25 == 0);
                    gc = stutter ? 18.0 : 0.0;
                    trueFrame = 14.0 + (stutter ? 22.0 : 0.0) + rng.nextGaussian() * 0.5;
                }
                case 6 -> { // Noisy and misleading observations
                    // Misleading features uncorrelated with target, plus heavy noise
                    chunk = rng.nextDouble();
                    entity = rng.nextDouble();
                    particle = rng.nextDouble();
                    trueFrame = 16.0 + 3.0 * Math.sin(t * 0.05) + rng.nextGaussian() * 4.0;
                }
                case 7 -> { // Repeated workload patterns (deterministic cycle correlated with features)
                    int phase = (t / 60) % 3;
                    if (phase == 0) {
                        chunk = 0.1; entity = 0.2; shader = false;
                    } else if (phase == 1) {
                        chunk = 0.7; entity = 0.3; shader = false;
                    } else {
                        chunk = 0.2; entity = 0.8; shader = true;
                    }
                    trueFrame = 11.0 + 14.0 * chunk + 12.0 * entity + (shader ? 6.0 : 0.0) + rng.nextGaussian() * 0.4;
                }
                case 9 -> { // Cold-start conditions (first 80 steps matter most, short 80-step window)
                    if (t >= 80) {
                        continue;
                    }
                    entity = 0.25 + 0.1 * Math.sin(t * 0.2);
                    trueFrame = 16.0 + 5.0 * entity + rng.nextGaussian() * 0.4;
                }
                default -> trueFrame = 16.0;
            }
            trueFrame = Math.max(1.0, trueFrame);

            // Evaluate previous step's 1-step-ahead predictions against trueFrame
            if (hasPrev && t >= startStep) {
                double tol = convTol * CONVERGENCE_TOL_FACTOR;
                accCaml.record(t, pendingCaml, trueFrame, tol);
                accNaive.record(t, pendingNaive, trueFrame, tol);
                accEwma.record(t, pendingEwma, trueFrame, tol);
            }

            double spread = Math.abs(trueFrame - ewma);
            engine.observeAndPredict(
                    trueFrame, ewma, spread, chunk, entity, particle,
                    gui, heap, gc, shader, srvRatio, pred
            );

            pendingCaml = pred.getPredictedTimeMs();
            pendingNaive = trueFrame;
            ewma = (1.0 - EWMA_ALPHA) * ewma + EWMA_ALPHA * trueFrame;
            pendingEwma = ewma;
            prevFrame = trueFrame;
            hasPrev = true;
        }

        printRow(label, accCaml);
        printRow("", accNaive);
        printRow("", accEwma);
        System.out.println("-".repeat(94));
    }

    private static void runServerScenario(String label, double convTol) {
        Random rng = new Random(8888L);
        ServerCamlPredictor server = new ServerCamlPredictor();
        CamlPrediction pred = new CamlPrediction();

        ErrorAccumulator accCaml = new ErrorAccumulator("ServerCAML Ridge");
        ErrorAccumulator accNaive = new ErrorAccumulator("Naive (last)");
        ErrorAccumulator accEwma = new ErrorAccumulator("EWMA (a=0.15)");

        double ewma = 22.0;
        boolean hasPrev = false;
        double pendingCaml = 22.0;
        double pendingNaive = 22.0;
        double pendingEwma = 22.0;

        for (int t = 0; t < STEPS; t++) {
            boolean overloadPhase = (t >= 200 && t < 380);
            boolean spike = (t == 90 || t == 480);
            double entity = overloadPhase ? 0.85 : 0.25;
            double chunk = (t % 80 >= 60 && t % 80 < 72) ? 0.75 : 0.1;
            double heap = 0.4 + 0.3 * (t / (double) STEPS);
            double trueTick = 18.0 + 28.0 * entity + 10.0 * chunk + (spike ? 45.0 : 0.0) + rng.nextGaussian() * 1.2;
            trueTick = Math.max(1.0, trueTick);

            if (hasPrev && t >= 20) {
                double tol = convTol * CONVERGENCE_TOL_FACTOR;
                accCaml.record(t, pendingCaml, trueTick, tol);
                accNaive.record(t, pendingNaive, trueTick, tol);
                accEwma.record(t, pendingEwma, trueTick, tol);
            }

            server.observeAndPredictTick(trueTick, ewma, Math.abs(trueTick - ewma), entity, chunk, heap, pred);
            pendingCaml = pred.getPredictedTimeMs();
            pendingNaive = trueTick;
            ewma = (1.0 - EWMA_ALPHA) * ewma + EWMA_ALPHA * trueTick;
            pendingEwma = ewma;
            hasPrev = true;
        }

        printRow(label, accCaml);
        printRow("", accNaive);
        printRow("", accEwma);
        System.out.println("-".repeat(94));
    }

    private static void printRow(String scenario, ErrorAccumulator acc) {
        String convStr = acc.convergenceStep >= 0 ? String.valueOf(acc.convergenceStep) : "n/a";
        System.out.printf("%-34s | %-18s | %7.3f | %7.3f | %8.3f | %5s%n",
                scenario, acc.name, acc.mae(), acc.rmse(), acc.maxErr, convStr);
    }

    private static void runClassifierComparison(String title, boolean nonAxisAligned, int samples, long seed) {
        Random rng = new Random(seed);
        FeatureNormalizer norm = FeatureNormalizer.createClientNormalizer();
        HeuristicWorkloadClassifier heuristic = new HeuristicWorkloadClassifier();
        OnlineWorkloadClassifier online = new OnlineWorkloadClassifier(FeatureVector.CLIENT_FEATURE_COUNT);
        FeatureVector fv = FeatureVector.forClient();
        double[] z = new double[FeatureVector.CLIENT_FEATURE_COUNT];
        double[] probs = new double[WorkloadCategory.COUNT];
        double budget = 1000.0 / 60.0;

        ClassificationMetrics mHeur = new ClassificationMetrics("Heuristic");
        ClassificationMetrics mOnline = new ClassificationMetrics("OnlineSoftmax");

        int evalStart = 150; // allow online model initial warmup before scoring both on identical held-out stream

        for (int t = 0; t < samples; t++) {
            double chunk = rng.nextDouble();
            double entity = rng.nextDouble();
            double particle = rng.nextDouble();
            double heap = 0.30 + 0.65 * rng.nextDouble();
            double gc = rng.nextDouble() < 0.08 ? 14.0 + rng.nextDouble() * 15.0 : 0.0;
            boolean shader = rng.nextBoolean();
            double srvRatio = 0.15 + 0.90 * rng.nextDouble();
            double frameMs = 9.0 + 10.0 * chunk + 11.0 * entity + 6.0 * particle + (shader ? 5.0 : 0.0) + rng.nextGaussian() * 0.6;
            double ewma = 14.0 + rng.nextGaussian() * 1.0;

            WorkloadCategory label;
            if (!nonAxisAligned) {
                // Standard axis-aligned labels matching typical single-cause heuristics
                if (srvRatio >= 0.85) {
                    label = WorkloadCategory.SERVER_TICK_BOUND;
                } else if (heap >= 0.85 || gc >= 12.0) {
                    label = WorkloadCategory.MEMORY_PRESSURE;
                } else if (chunk >= 0.65 && (frameMs - ewma) >= budget * 0.45) {
                    label = WorkloadCategory.TRANSIENT_LOADING;
                } else if (chunk >= 0.50 && frameMs >= budget * 0.90) {
                    label = WorkloadCategory.CHUNK_BOUND;
                } else if (entity >= 0.55 && frameMs >= budget * 0.85) {
                    label = WorkloadCategory.ENTITY_HEAVY;
                } else if (frameMs >= budget * 0.95) {
                    label = WorkloadCategory.RENDER_BOUND;
                } else {
                    label = WorkloadCategory.STABLE;
                }
            } else {
                // Coupled / shifted boundary where single-feature thresholds misclassify
                double renderScore = (shader ? 0.55 : 0.0) + 0.65 * particle + 0.03 * frameMs;
                double chunkScore = 0.95 * chunk + 0.02 * (frameMs - ewma);
                double entityScore = 1.05 * entity + 0.15 * particle;
                double memScore = 1.15 * heap + 0.04 * gc;
                double srvScore = 1.20 * srvRatio;
                if (srvScore > 1.18) {
                    label = WorkloadCategory.SERVER_TICK_BOUND;
                } else if (memScore > 1.02) {
                    label = WorkloadCategory.MEMORY_PRESSURE;
                } else if (chunkScore > 0.72 && (frameMs - ewma) > 3.5) {
                    label = WorkloadCategory.TRANSIENT_LOADING;
                } else if (chunkScore > entityScore && chunkScore > renderScore && chunkScore > 0.55) {
                    label = WorkloadCategory.CHUNK_BOUND;
                } else if (entityScore > renderScore && entityScore > 0.55) {
                    label = WorkloadCategory.ENTITY_HEAVY;
                } else if (renderScore > 0.95) {
                    label = WorkloadCategory.RENDER_BOUND;
                } else {
                    label = WorkloadCategory.STABLE;
                }
            }

            fv.setClientFeatures(frameMs, ewma, Math.abs(frameMs - ewma),
                    chunk, entity, particle, false, heap, gc, shader, srvRatio);
            norm.normalize(fv.rawArray(), z, true);

            if (t >= evalStart) {
                long h0 = System.nanoTime();
                WorkloadCategory hp = heuristic.classify(fv, z, budget, probs);
                long h1 = System.nanoTime();
                mHeur.record(hp, label, h1 - h0);

                long o0 = System.nanoTime();
                WorkloadCategory op = online.classify(fv, z, budget, probs);
                long o1 = System.nanoTime();
                mOnline.record(op, label, o1 - o0);
            }

            // Train AFTER prediction (prequential, zero leakage)
            online.train(z, label);
        }

        System.out.printf("  %s (scored=%d samples)%n", title, samples - evalStart);
        System.out.printf("    %-15s accuracy=%.3f  macroF1=%.3f  latency=%.1f ns/op%n",
                mHeur.name, mHeur.accuracy(), mHeur.macroF1(), mHeur.nsPerOp());
        System.out.printf("    %-15s accuracy=%.3f  macroF1=%.3f  latency=%.1f ns/op%n",
                mOnline.name, mOnline.accuracy(), mOnline.macroF1(), mOnline.nsPerOp());
    }

    private static void runPerformanceBenchmarks() {
        CamlEngine client = new CamlEngine();
        ServerCamlPredictor server = new ServerCamlPredictor();
        HeuristicWorkloadClassifier heuristic = new HeuristicWorkloadClassifier();
        OnlineWorkloadClassifier online = new OnlineWorkloadClassifier(FeatureVector.CLIENT_FEATURE_COUNT);
        FeatureVector fv = FeatureVector.forClient();
        double[] z = new double[FeatureVector.CLIENT_FEATURE_COUNT];
        double[] probs = new double[WorkloadCategory.COUNT];
        CamlPrediction pred = new CamlPrediction();

        fv.setClientFeatures(15.4, 15.2, 0.5, 0.15, 0.25, 0.08, false, 0.45, 0.0, false, 0.25);
        Arrays.fill(z, 0.1);
        online.train(z, WorkloadCategory.STABLE);

        // JIT warmup
        for (int i = 0; i < 20_000; i++) {
            client.observeAndPredict(15.4, 15.2, 0.5, 0.15, 0.25, 0.08, false, 0.45, 0.0, false, 0.25, pred);
            client.predictOnly(fv, pred);
            server.observeAndPredictTick(22.0, 21.5, 1.0, 0.2, 0.1, 0.4, pred);
            heuristic.classify(fv, z, 16.67, probs);
            online.classify(fv, z, 16.67, probs);
        }

        int iters = 200_000;
        long t0 = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            client.observeAndPredict(15.4 + (i & 3) * 0.1, 15.2, 0.5, 0.15, 0.25, 0.08, false, 0.45, 0.0, false, 0.25, pred);
        }
        long t1 = System.nanoTime();

        long t2 = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            client.predictOnly(fv, pred);
        }
        long t3 = System.nanoTime();

        long t4 = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            server.observeAndPredictTick(22.0 + (i & 3) * 0.2, 21.5, 1.0, 0.2, 0.1, 0.4, pred);
        }
        long t5 = System.nanoTime();

        long t6 = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            heuristic.classify(fv, z, 16.67, probs);
        }
        long t7 = System.nanoTime();

        long t8 = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            online.classify(fv, z, 16.67, probs);
        }
        long t9 = System.nanoTime();

        System.out.printf("  CamlEngine.observeAndPredict        : %6.1f ns/op%n", (t1 - t0) / (double) iters);
        System.out.printf("  CamlEngine.predictOnly              : %6.1f ns/op%n", (t3 - t2) / (double) iters);
        System.out.printf("  ServerCamlPredictor.observeAndPred  : %6.1f ns/op%n", (t5 - t4) / (double) iters);
        System.out.printf("  HeuristicWorkloadClassifier.classify: %6.1f ns/op%n", (t7 - t6) / (double) iters);
        System.out.printf("  OnlineWorkloadClassifier.classify   : %6.1f ns/op%n", (t9 - t8) / (double) iters);

        java.lang.management.ThreadMXBean base = ManagementFactory.getThreadMXBean();
        if (base instanceof ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
            sunBean.setThreadAllocatedMemoryEnabled(true);
            long tid = Thread.currentThread().getId();
            long a0 = sunBean.getThreadAllocatedBytes(tid);
            for (int i = 0; i < 50_000; i++) {
                client.observeAndPredict(15.4, 15.2, 0.5, 0.15, 0.25, 0.08, false, 0.45, 0.0, false, 0.25, pred);
            }
            long cBytes = sunBean.getThreadAllocatedBytes(tid) - a0;
            long a1 = sunBean.getThreadAllocatedBytes(tid);
            for (int i = 0; i < 50_000; i++) {
                server.observeAndPredictTick(22.0, 21.5, 1.0, 0.2, 0.1, 0.4, pred);
            }
            long sBytes = sunBean.getThreadAllocatedBytes(tid) - a1;
            System.out.printf("  Steady-state heap alloc (50k ops)   : client=%d bytes, server=%d bytes%n", cBytes, sBytes);
        }
    }
}
