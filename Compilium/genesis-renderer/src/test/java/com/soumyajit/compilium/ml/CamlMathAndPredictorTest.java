package com.soumyajit.compilium.ml;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CamlMathAndPredictorTest {

    @Test
    void huberRidgeFiniteDifferenceGradientCheck() {
        OnlineRidgePredictor predictor = new OnlineRidgePredictor(
                4, 0.05, 0.01, 0.15, 2.5, 50.0, 0.05, 10, -1000.0, 1000.0
        );
        predictor.setWeight(0, 1.2);
        predictor.setWeight(1, -0.8);
        predictor.setWeight(2, 0.5);
        predictor.setWeight(3, -1.7);
        predictor.setBias(10.0);

        double[] z = {0.7, -1.3, 2.1, 0.4};
        double[] gradW = new double[4];
        double eps = 1e-6;

        // Test both quadratic region (|r| < delta) and linear tail (|r| > delta)
        double[] targets = {predictor.predictLinearUnclamped(z) - 1.1, predictor.predictLinearUnclamped(z) - 9.0,
                predictor.predictLinearUnclamped(z) + 12.0};
        for (double target : targets) {
            double gradB = predictor.computeGradient(z, target, gradW);

            for (int i = 0; i < 4; i++) {
                double orig = predictor.getWeight(i);
                predictor.setWeight(i, orig + eps);
                double lossPlus = predictor.computeLoss(z, target);
                predictor.setWeight(i, orig - eps);
                double lossMinus = predictor.computeLoss(z, target);
                predictor.setWeight(i, orig);

                double fd = (lossPlus - lossMinus) / (2.0 * eps);
                assertEquals(fd, gradW[i], 1e-5,
                        "Weight gradient mismatch at dim " + i + " for target=" + target);
            }

            double origB = predictor.getBias();
            predictor.setBias(origB + eps);
            double lossPlusB = predictor.computeLoss(z, target);
            predictor.setBias(origB - eps);
            double lossMinusB = predictor.computeLoss(z, target);
            predictor.setBias(origB);

            double fdB = (lossPlusB - lossMinusB) / (2.0 * eps);
            assertEquals(fdB, gradB, 1e-5, "Bias gradient mismatch for target=" + target);
        }
    }

    @Test
    void onlineRidgeConvergesOnLinearNoisyAndDriftedPatterns() {
        Random rng = new Random(42L);
        OnlineRidgePredictor predictor = new OnlineRidgePredictor(
                3, 0.10, 0.03, 1e-3, 10.0, 30.0, 0.05, 16, -200.0, 200.0
        );

        double[] trueW = {3.0, -2.0, 1.5};
        double trueB = 18.0;
        double[] x = new double[3];

        // 1. Clean linear convergence
        for (int t = 0; t < 400; t++) {
            double y = trueB;
            for (int i = 0; i < 3; i++) {
                x[i] = rng.nextGaussian();
                y += trueW[i] * x[i];
            }
            predictor.update(x, y);
        }
        for (int i = 0; i < 3; i++) {
            assertEquals(trueW[i], predictor.getWeight(i), 0.25, "Linear weight " + i);
        }
        assertEquals(trueB, predictor.getBias(), 0.25, "Linear bias");
        assertTrue(predictor.getEwmaMae() < 0.35, "Expected low clean MAE, got " + predictor.getEwmaMae());

        // 2. Noisy convergence (still close to true linear relation)
        for (int t = 0; t < 500; t++) {
            double y = trueB;
            for (int i = 0; i < 3; i++) {
                x[i] = rng.nextGaussian();
                y += trueW[i] * x[i];
            }
            y += rng.nextGaussian() * 0.6;
            predictor.update(x, y);
        }
        for (int i = 0; i < 3; i++) {
            assertEquals(trueW[i], predictor.getWeight(i), 0.6, "Noisy weight " + i);
        }

        // 3. Regime drift adaptation
        double driftedB = 42.0;
        double[] driftedW = {-1.5, 4.0, 0.5};
        for (int t = 0; t < 800; t++) {
            double y = driftedB;
            for (int i = 0; i < 3; i++) {
                x[i] = rng.nextGaussian();
                y += driftedW[i] * x[i];
            }
            predictor.update(x, y);
        }
        assertEquals(driftedB, predictor.getBias(), 1.5, "Drifted bias");
        assertEquals(driftedW[1], predictor.getWeight(1), 0.8, "Drifted weight 1");
    }

    @Test
    void featureNormalizerRejectsInvalidAndWinsorizesOutliers() {
        FeatureNormalizer norm = FeatureNormalizer.createClientNormalizer();
        double[] valid = {16.6, 16.5, 1.0, 0.1, 0.2, 0.05, 0.0, 0.45, 0.0, 0.0, 0.25, 0.1};
        double[] out = new double[FeatureVector.CLIENT_FEATURE_COUNT];

        for (int i = 0; i < 40; i++) {
            valid[0] = 16.0 + (i % 5) * 0.2;
            valid[11] = valid[0] - valid[1];
            assertTrue(norm.normalize(valid, out, true));
        }
        assertTrue(norm.isWarmupComplete());
        double meanBefore = norm.getMean(0);
        long countBefore = norm.getCount();

        // NaN rejection
        double[] nanVec = valid.clone();
        nanVec[0] = Double.NaN;
        assertFalse(norm.normalize(nanVec, out, true));

        // Infinity rejection
        double[] infVec = valid.clone();
        infVec[3] = Double.POSITIVE_INFINITY;
        assertFalse(norm.normalize(infVec, out, true));

        // Negative invalid bound rejection
        double[] negVec = valid.clone();
        negVec[0] = -5.0;
        assertFalse(norm.normalize(negVec, out, true));

        // Out-of-range heap pressure rejection
        double[] heapBad = valid.clone();
        heapBad[FeatureVector.IDX_HEAP_PRESSURE] = 1.5;
        assertFalse(norm.normalize(heapBad, out, true));

        // Extreme out-of-bounds value rejection
        double[] extremeBad = valid.clone();
        extremeBad[FeatureVector.IDX_FRAME_TIME_MS] = 1_000_000.0;
        assertFalse(norm.normalize(extremeBad, out, true));

        assertEquals(5L, norm.getRejectedCount());
        assertEquals(countBefore, norm.getCount());
        assertEquals(meanBefore, norm.getMean(0), 1e-12);

        // Valid-but-spiky outlier must be flagged and winsorized to [-clipZ, clipZ]
        double[] spike = valid.clone();
        spike[FeatureVector.IDX_FRAME_TIME_MS] = 250.0;
        spike[FeatureVector.IDX_FRAME_DELTA_MS] = 233.5;
        assertTrue(norm.normalize(spike, out, true));
        assertTrue(norm.isLastOutlier());
        assertEquals(1L, norm.getOutlierCount());
        for (double z : out) {
            assertTrue(Double.isFinite(z));
            assertTrue(Math.abs(z) <= norm.getClipZ() + 1e-12);
        }
        // Running mean must remain strongly protected against a single 250ms spike
        assertTrue(Math.abs(norm.getMean(0) - meanBefore) < 2.0,
                "Mean shifted too much after single spike: " + norm.getMean(0));
    }

    @Test
    void numericalStabilityOver100kSteps() {
        Random rng = new Random(1337L);
        CamlEngine engine = new CamlEngine();
        CamlPrediction pred = new CamlPrediction();

        double ewma = 16.6;
        for (int i = 0; i < 120_000; i++) {
            double base = 14.0 + 6.0 * Math.sin(i * 0.002) + rng.nextGaussian() * 1.5;
            if (i % 500 == 0) {
                base += 120.0; // periodic massive spike
            }
            double frameMs = Math.max(0.5, base);
            ewma = 0.9 * ewma + 0.1 * frameMs;
            double chunk = Math.max(0.0, Math.min(2.0, 0.2 + 0.4 * Math.sin(i * 0.005) + (i % 500 == 0 ? 1.2 : 0.0)));
            double entity = Math.max(0.0, 0.3 + 0.3 * Math.cos(i * 0.003));
            double particle = Math.max(0.0, 0.15 + 0.15 * rng.nextDouble());
            double heap = Math.max(0.1, Math.min(0.98, 0.45 + 0.35 * ((i % 2000) / 2000.0)));
            double gcMs = (i % 2000 == 1999) ? 45.0 : 0.0;

            boolean ok = engine.observeAndPredict(
                    frameMs, ewma, Math.abs(frameMs - ewma),
                    chunk, entity, particle,
                    (i % 1000) < 50, heap, gcMs,
                    (i % 20000) >= 10000,
                    0.35 + 0.2 * rng.nextDouble(),
                    pred
            );
            assertTrue(ok);
            assertTrue(pred.isValid());
            assertTrue(Double.isFinite(pred.getPredictedTimeMs()));
            assertTrue(Double.isFinite(pred.getConfidence()));
            assertTrue(pred.getConfidence() >= 0.0 && pred.getConfidence() <= 1.0);
            assertTrue(pred.getPredictedTimeMs() >= 0.1 && pred.getPredictedTimeMs() <= 1000.0);
        }

        assertTrue(Double.isFinite(engine.getEwmaMae()));
        assertTrue(Double.isFinite(engine.getEwmaRmse()));
        assertTrue(engine.getPredictor().getWeightNorm() <= 25.0001);
    }

    @Test
    void onlineWorkloadClassifierLearnsAndStaysNumericallyStable() {
        OnlineWorkloadClassifier clf = new OnlineWorkloadClassifier(FeatureVector.CLIENT_FEATURE_COUNT);
        double[] z = new double[FeatureVector.CLIENT_FEATURE_COUNT];
        double[] probs = new double[WorkloadCategory.COUNT];
        FeatureVector fv = FeatureVector.forClient();

        // Extreme logits test for softmax stability
        for (int i = 0; i < z.length; i++) {
            z[i] = (i % 2 == 0) ? 100.0 : -100.0;
        }
        for (int t = 0; t < 20; t++) {
            assertTrue(clf.train(z, WorkloadCategory.RENDER_BOUND));
        }
        clf.classify(fv, z, 16.67, probs);
        double sum = 0.0;
        for (double p : probs) {
            assertTrue(Double.isFinite(p) && p >= 0.0);
            sum += p;
        }
        assertEquals(1.0, sum, 1e-6);

        // Clean separability learning
        clf.reset();
        Random rng = new Random(99L);
        for (int t = 0; t < 300; t++) {
            boolean heavy = (t % 2 == 0);
            for (int i = 0; i < z.length; i++) {
                z[i] = rng.nextGaussian() * 0.2;
            }
            if (heavy) {
                z[FeatureVector.IDX_ENTITY_PRESSURE] = 2.0 + rng.nextGaussian() * 0.1;
                clf.train(z, WorkloadCategory.ENTITY_HEAVY);
            } else {
                z[FeatureVector.IDX_FRAME_TIME_MS] = -1.5 + rng.nextGaussian() * 0.1;
                clf.train(z, WorkloadCategory.STABLE);
            }
        }
        for (int i = 0; i < z.length; i++) {
            z[i] = 0.0;
        }
        z[FeatureVector.IDX_ENTITY_PRESSURE] = 2.0;
        assertEquals(WorkloadCategory.ENTITY_HEAVY, clf.classify(fv, z, 16.67, probs));
        assertTrue(clf.getLastConfidence() > 0.7);
    }
}
