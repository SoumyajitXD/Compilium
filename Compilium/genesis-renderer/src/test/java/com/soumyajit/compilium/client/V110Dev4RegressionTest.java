package com.soumyajit.compilium.client;

import com.soumyajit.compilium.caie.AdaptiveAdvisory;
import com.soumyajit.compilium.caie.AdaptiveEngine;
import com.soumyajit.compilium.caie.CaieDiagnosticState;
import com.soumyajit.compilium.caie.WorkloadClassifier;
import com.soumyajit.compilium.ml.CamlPrediction;
import com.soumyajit.compilium.ml.FeatureVector;
import com.soumyajit.compilium.ml.HeuristicWorkloadClassifier;
import com.soumyajit.compilium.ml.ServerCamlPredictor;
import com.soumyajit.compilium.ml.WorkloadCategory;
import com.soumyajit.compilium.server.ServerCaieEngine;
import com.soumyajit.compilium.server.ServerTickObserver;
import com.soumyajit.compilium.server.ServerWorkloadState;
import com.soumyajit.compilium.optimization.ChunkReloadCoalescer;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class V110Dev4RegressionTest {

    @Test
    void singleMinorGcDoesNotContaminateHealthyWindow() {
        assertFalse(DiagnosticAdaptiveRuntime.isWindowGcContaminated(10, 10, 0.0, 0.45));
        assertFalse(DiagnosticAdaptiveRuntime.isWindowGcContaminated(10, 11, 0.01, 0.55));
        assertTrue(DiagnosticAdaptiveRuntime.isWindowGcContaminated(10, 11, 0.08, 0.55));
        assertTrue(DiagnosticAdaptiveRuntime.isWindowGcContaminated(10, 11, 0.01, 0.90));
        assertTrue(DiagnosticAdaptiveRuntime.isWindowGcContaminated(10, 12, 0.0, 0.45));
        assertTrue(DiagnosticAdaptiveRuntime.isWindowGcContaminated(-1, 5, 0.0, 0.45));
        assertTrue(DiagnosticAdaptiveRuntime.isWindowGcContaminated(5, 4, 0.0, 0.45));
    }

    @Test
    void vetoedAdvisoryKeepsCategoryAndConfidenceConsistent() {
        AdaptiveEngine engine = new AdaptiveEngine();
        // Warm up forecaster so forecaster confidence would be high (~0.90+) if leaked.
        for (int i = 0; i < 60; i++) {
            engine.observeFrame(5.5);
        }
        AdaptiveAdvisory lowConf = new AdaptiveAdvisory(
                18.0, 1.08, 0.35, WorkloadCategory.ENTITY_HEAVY.name(), true, false, true
        );
        var decision = engine.acceptAdvisory(lowConf, 0.60);
        assertTrue(decision.isVetoed());
        assertEquals("low confidence", decision.vetoReason());

        CaieDiagnosticState state = engine.diagnosticState();
        assertEquals("ENTITY_HEAVY", state.workloadCategory());
        assertEquals(0.35, state.predictionConfidence(), 1e-6);
        assertEquals("low confidence", state.vetoReason());
    }

    @Test
    void highEntityCollapseClassifiesAsEntityHeavy() {
        HeuristicWorkloadClassifier classifier = new HeuristicWorkloadClassifier();
        FeatureVector fv = FeatureVector.forClient();
        fv.setClientFeatures(50.1, 45.0, 8.0, 0.0, 1.0, 0.2, false, 0.55, 0.0, false, 0.0);
        double[] probs = new double[WorkloadCategory.COUNT];
        WorkloadCategory cat = classifier.classify(fv, null, 1000.0 / 240.0, probs);
        assertEquals(WorkloadCategory.ENTITY_HEAVY, cat);
        assertTrue(classifier.getLastConfidence() >= 0.85,
                "Expected high confidence for saturated entity load, got " + classifier.getLastConfidence());
    }

    @Test
    void gpuPressureConfidenceScalesWithSeverity() {
        double target240 = 1000.0 / 240.0;
        double[] gpuTimes = {4.4, 5.4, 6.6, 7.2, 12.6};
        double prev = 0.0;
        for (double gpu : gpuTimes) {
            WorkloadClassifier.Result res = WorkloadClassifier.classify(new WorkloadClassifier.RichSignals(
                    true, Math.max(target240, gpu), target240, 0.01,
                    gpu, true, false, false, 0, 0.0, 10.0, 0.45, 0L, false, null
            ));
            assertEquals(WorkloadClassifier.Kind.GPU_PRESSURE_SUSPECTED, res.kind());
            assertTrue(res.confidence() > prev,
                    "Expected GPU pressure confidence to increase with GPU time; gpu=" + gpu
                            + " conf=" + res.confidence() + " prev=" + prev);
            prev = res.confidence();
        }
    }

    @Test
    void serverWatchdogStrictlyEnforcesWarmupAndSustainedOverloadTicks() {
        AtomicReference<Double> heap = new AtomicReference<>(0.40);
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.10, 1, heap::get);
        ServerCaieEngine engine = new ServerCaieEngine(observer);
        engine.configure(true, true, 40.0, 60, 60, 0.85, 40, 20);
        engine.start();

        // First 19 severe overload ticks must remain WARMING_UP.
        for (int i = 0; i < 19; i++) {
            assertEquals(ServerWorkloadState.WARMING_UP, engine.onTick(260.0));
        }
        // Ticks 20..59 must NOT prematurely escalate to CRITICAL_OVERLOAD.
        for (int i = 19; i < 59; i++) {
            ServerWorkloadState st = engine.onTick(260.0);
            assertNotEquals(ServerWorkloadState.CRITICAL_OVERLOAD, st,
                    "Premature CRITICAL_OVERLOAD at tick " + (i + 1));
        }
        // Tick 60 reaches sustainedOverloadTicks (60) -> CRITICAL_OVERLOAD.
        assertEquals(ServerWorkloadState.CRITICAL_OVERLOAD, engine.onTick(260.0));
    }

    @Test
    void serverMlPredictorTracksSevereOverloadWithoutConfidenceCollapse() {
        ServerCamlPredictor predictor = new ServerCamlPredictor(40.0, 0.90, 1);
        CamlPrediction out = new CamlPrediction();
        // Warm up with normal ticks
        for (int i = 0; i < 15; i++) {
            assertTrue(predictor.observeAndPredictTick(18.0, 18.0, 1.0, 0.1, 0.1, 0.4, out));
        }
        // Transition to real severe overload (262.3 ms)
        for (int i = 0; i < 20; i++) {
            assertTrue(predictor.observeAndPredictTick(262.3, 220.0 + i * 2.0, 30.0, 0.8, 0.2, 0.5, out));
        }
        assertTrue(out.isValid());
        assertTrue(out.isSustainedOverload());
        assertTrue(out.getPredictedTimeMs() >= 150.0,
                "Expected calibrated server prediction >= 150ms during severe overload, got " + out.getPredictedTimeMs());
        assertTrue(out.getConfidence() >= 0.40,
                "Expected non-collapsed confidence during sustained overload, got " + out.getConfidence());
    }

    @Test
    void redundantChunkBuilderReloadIsCoalesced() {
        assertTrue(ChunkReloadCoalescer.shouldSkipRedundantReload(true, true, true, 10_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantReload(false, true, true, 10_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantReload(true, false, true, 10_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantReload(true, true, false, 10_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantReload(true, true, true, 300_000_000L));
        assertFalse(ChunkReloadCoalescer.shouldSkipRedundantReload(true, true, true, -1L));
    }
}
