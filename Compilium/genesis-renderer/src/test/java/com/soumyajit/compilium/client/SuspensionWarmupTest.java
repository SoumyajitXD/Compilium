package com.soumyajit.compilium.client;

import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.AdaptiveEngine;
import com.soumyajit.compilium.caie.ParticleAdaptiveAction;
import com.soumyajit.compilium.caie.WorkloadClassifier;
import com.soumyajit.compilium.compatibility.ModCompatibility.OculusState;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SuspensionWarmupTest {
    private static final long SECOND = 1_000_000_000L;
    private static final long WARMUP = CaieLifecycle.WARMUP_NANOS;
    private static final long LONG = CaieLifecycle.LONG_INTERRUPTION_NANOS;
    private static final Map<String, AdaptiveController.Estimate> LEARNING =
            Map.of("p0_e0_s0:previous_action", new AdaptiveController.Estimate(3, 2, 0));

    enum Interruption { GUI, FOCUS, BOTH, FRAME_CAP, NO_RENDER, PLAYER_MISSING, OVERLAY, PAUSE }
    enum Transition { WORLD, DIMENSION, RENDERER, SHADERS, PIPELINE, CONFIG }
    enum Shutdown { DISABLE, UNLOAD, DISPOSE }

    @Test
    void createsOnFirstAvailableFrameAndStartsNormalWarmupWithoutAnInterval() {
        Scenario s = new Scenario();
        s.gui = true;
        s.present(Double.NaN);
        assertNull(s.runtime());
        s.gui = false;
        s.present(Double.NaN);
        assertNotNull(s.runtime());
        assertEquals(15, s.warmup());
        assertEquals(LEARNING, s.runtime().snapshot());
        s.advance(WARMUP - 1, 35);
        assertEmptyObservations(s);
        s.advance(1, 35);
        s.run(3, 35);
        assertEquals(35, s.runtime().latestMeanMs());
        assertFalse(s.runtime().safetyTripped(), s.runtime().safetyReason());
    }

    @Test
    void loadingLearningDefersCreationThenRestoresTheLoadedEstimates() {
        Scenario s = new Scenario();
        s.learningReady = false;
        s.present(40);
        s.advance(WARMUP, 40);
        assertNull(s.runtime());
        s.learningReady = true;
        s.present(Double.NaN);
        assertEquals(15, s.warmup());
        assertEquals(LEARNING, s.runtime().snapshot());
        assertEmptyObservations(s);
    }

    @ParameterizedTest
    @EnumSource(Interruption.class)
    void interruptionsPauseUnfinishedWarmupAndIgnoreRepeatedUnavailableFrames(Interruption kind) {
        Scenario s = new Scenario();
        s.present(35);
        var original = s.runtime();
        s.advance(5 * SECOND, 35);
        s.interrupt(kind, true);
        s.present(50);
        s.advance(10 * SECOND, 50);
        if (kind == Interruption.BOTH) {
            s.gui = false;
            s.advance(SECOND, 50);
            assertEquals(10, s.warmup());
        }
        assertSame(original, s.runtime());
        assertEquals(10, s.warmup());
        assertEmptyObservations(s);
        s.interrupt(kind, false);
        s.present(50);
        s.advance(10 * SECOND - 1, 35);
        assertEmptyObservations(s);
        s.advance(1, 35);
        s.run(3, 35);
        assertEquals(35, s.runtime().latestMeanMs());
    }

    @Test
    void completedWarmupSurvivesMultipleCyclesButPartialWindowsDoNot() {
        Scenario s = new Scenario();
        s.present(31);
        s.advance(WARMUP, 31);
        s.run(3, 31);
        assertEquals(31, s.runtime().latestMeanMs());
        assertEquals(1, s.runtime().stutterRate());
        for (Interruption kind : List.of(Interruption.GUI, Interruption.FOCUS, Interruption.BOTH)) {
            s.interrupt(kind, true);
            s.present(500);
            assertEmptyObservations(s);
            s.advance(8 * SECOND, 500);
            s.interrupt(kind, false);
            s.present(500);
            assertEquals(0, s.warmup());
            assertEmptyObservations(s);
            s.run(1, 12);
            assertTrue(Double.isNaN(s.runtime().latestMeanMs()), "requires a full fresh window");
            s.run(2, 12);
            assertEquals(12, s.runtime().latestMeanMs());
            assertEquals(0, s.runtime().stutterRate(), "feature extraction needs a fresh frame ring");
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void longInterruptionBoundaryUsesFirstUnavailableFrameAndKeepsLearning(long offset) {
        Scenario s = new Scenario();
        s.present(31);
        s.advance(WARMUP, 31);
        s.run(3, 31);
        assertEquals(31, s.runtime().latestMeanMs());
        s.gui = true;
        s.present(100);
        s.advance(LONG - 2, 100);
        s.gui = false;
        s.advance(2 + offset, 100);
        assertEquals(offset < 0 ? 0 : 15, s.warmup());
        assertEmptyObservations(s);
        assertEquals(LEARNING, s.runtime().snapshot());
        if (offset >= 0) {
            s.advance(WARMUP - 1, 13);
            assertEmptyObservations(s);
            s.advance(1, 13);
        }
        s.run(3, 13);
        assertEquals(13, s.runtime().latestMeanMs());
    }

    @Test
    void repeatedLongInterruptionsRestartFullWarmupEvenDuringNewWarmup() {
        Scenario s = new Scenario();
        s.present(20);
        s.advance(WARMUP + 1, 20);
        for (int i = 0; i < 3; i++) {
            s.focused = false;
            s.present(200);
            s.focused = true;
            s.advance(LONG, 200);
            assertEquals(15, s.warmup());
            s.advance(4 * SECOND, 20);
            assertEquals(11, s.warmup());
            assertEmptyObservations(s);
        }
        s.advance(11 * SECOND, 20);
        s.run(3, 20);
        assertEquals(20, s.runtime().latestMeanMs());
    }

    @Test
    void longPresentationGapWithoutUnavailableCallbacksAlsoStartsFresh() {
        Scenario s = new Scenario();
        s.activateOverride();
        s.advance(LONG, 60_000);
        assertFalse(s.action.mutated);
        assertEquals(1, s.action.rollbacks);
        assertEquals(15, s.warmup());
        assertEquals(LEARNING, s.runtime().snapshot());
        assertEmptyObservations(s);
    }

    @ParameterizedTest
    @CsvSource({
            "WORLD, false", "WORLD, true", "DIMENSION, false", "DIMENSION, true",
            "RENDERER, false", "RENDERER, true", "SHADERS, false", "SHADERS, true",
            "PIPELINE, false", "PIPELINE, true",
            "CONFIG, false", "CONFIG, true"
    })
    void contextChangesDiscardIncompatibleObservationAndRollbackOverrides(Transition change, boolean suspended) {
        Scenario s = new Scenario();
        if (change == Transition.PIPELINE) s.shaders = OculusState.SHADERS_ENABLED;
        s.activateOverride();
        var original = s.runtime();
        if (suspended) {
            s.gui = true;
            s.present(500);
        }
        switch (change) {
            case WORLD -> s.world = new Object();
            case DIMENSION -> s.dimension = "nether";
            case RENDERER -> s.lifecycle.rendererReloaded();
            case SHADERS -> s.shaders = OculusState.SHADERS_ENABLED;
            case PIPELINE -> s.pipelineGeneration++;
            case CONFIG -> s.settings = settings("BALANCED", 60, Map.of("culling.useMaxEntityDistance", true));
        }
        s.present(Double.NaN);
        assertFalse(s.action.mutated);
        assertEquals(1, s.action.rollbacks);
        if (suspended) {
            if (change != Transition.RENDERER) assertNull(s.runtime(), "retire on the unavailable frame");
            s.advance(20 * SECOND, 500);
            s.gui = false;
            s.present(500);
        }
        if (change == Transition.RENDERER) assertSame(original, s.runtime());
        else assertNotSame(original, s.runtime());
        assertEquals(15, s.warmup());
        assertEmptyObservations(s);
        assertEquals(LEARNING, s.runtime().snapshot());
        s.advance(WARMUP, 13);
        s.run(3, 13);
        assertEquals(13, s.runtime().latestMeanMs());
        assertEquals(1, s.action.applies);
    }

    @Test
    void rendererReloadWaitsForAnAvailablePresentationBeforeStartingWarmup() {
        Scenario s = new Scenario();
        s.activateOverride();
        s.lifecycle.rendererReloaded();
        assertFalse(s.action.mutated);
        s.advance(20 * SECOND, Double.NaN);
        assertEquals(15, s.warmup());
        assertEmptyObservations(s);
        s.advance(WARMUP, 12);
        s.run(3, 12);
        assertEquals(12, s.runtime().latestMeanMs());
    }

    @Test
    void shaderGenerationChangeCanRetireOverridesBeforeTheNextPresentation() {
        Scenario s = new Scenario();
        s.shaders = OculusState.SHADERS_ENABLED;
        s.activateOverride();
        var first = s.runtime();
        s.lifecycle.checkShaderContext(s.shaders, s.pipelineGeneration);
        assertSame(first, s.runtime());
        s.pipelineGeneration++;
        s.lifecycle.checkShaderContext(s.shaders, s.pipelineGeneration);
        assertNull(s.runtime());
        assertFalse(s.action.mutated);
        assertEquals(1, s.action.rollbacks);
        s.present(Double.NaN);
        assertNotSame(first, s.runtime());
        assertEquals(15, s.warmup());
    }

    @Test
    void suspensionRollsBackOnceAndResumesWithoutReplayingAnOverride() {
        Scenario s = new Scenario();
        s.activateOverride();
        s.gui = true;
        s.present(500);
        s.run(5, 500);
        assertFalse(s.action.mutated);
        assertEquals(1, s.action.rollbacks);
        s.gui = false;
        s.present(500);
        s.run(40, 10);
        assertFalse(s.action.mutated);
        assertEquals(1, s.action.applies);
        assertEquals(1, s.action.rollbacks);
        assertEquals("within target", s.runtime().lastDecisionExplanation());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void configChangeKeepsNewManualValueWhenClearingActualParticleOverride(boolean suspended) {
        ParticleSettings particles = new ParticleSettings();
        var action = new ParticleAdaptiveAction(particles, ParticleAdaptiveAction.Level.GENTLE);
        Scenario s = new Scenario(action);
        s.present(35);
        s.advance(WARMUP, 35);
        s.run(7, 35);
        assertTrue(particles.effectiveBudget() < 200);
        if (suspended) {
            s.gui = true;
            s.present(500);
        }
        particles.manual = 160;
        particles.version++;
        s.settings = settings("BALANCED", 60, Map.of("rendering.cosmeticParticleBudget", 160));
        s.present(Double.NaN);
        assertEquals(160, particles.effectiveBudget());
        assertEquals(1, particles.clears);
        s.gui = false;
        s.present(35);
        s.run(5, 10);
        assertEquals(160, particles.effectiveBudget());
        assertEquals(1, particles.clears);
    }

    @Test
    void failedRollbackBlocksReplacementUntilOwnershipIsReleased() {
        Scenario s = new Scenario();
        s.activateOverride();
        var original = s.runtime();
        s.action.failRollback = true;
        s.focused = false;
        s.present(500);
        assertEquals(AdaptiveController.State.DEGRADED, original.controllerState());
        assertEmptyObservations(s);
        s.world = new Object();
        s.focused = true;
        s.present(20);
        assertSame(original, s.runtime());
        assertTrue(s.action.mutated);
        assertEquals(1, s.action.applies);
        assertEquals(0, s.retirements);

        s.action.failRollback = false;
        s.present(20);
        assertNotSame(original, s.runtime());
        assertFalse(s.action.mutated);
        assertEquals(1, s.retirements);
        assertEquals(15, s.warmup());
        assertEmptyObservations(s);
    }

    @Test
    void shaderLearningCannotCrossOwners() {
        var e = new AdaptiveController.Estimate(1, 1, 0);
        assertEquals(Map.of("p0_e0_s0:test", e), DiagnosticAdaptiveRuntime.portableLearning(
                Map.of("p0_e0_s0:test", e, "p0_e0_s1:test", e, "legacy:test", e)));
    }

    @Test
    void partialRollbackRetriesOnlyTheRemainingOverride() {
        Change first = new Change("first");
        Change second = new Change("second");
        Scenario s = new Scenario(first, second);
        s.settings = settings("AGGRESSIVE", 120);
        s.present(32);
        s.advance(WARMUP, 32);
        // Give the baseline realistic dispersion so the treatment does not look like a regime change.
        for (int frame = 0; frame < 180 && !first.mutated; frame++) {
            int ms = 30 + (frame % 5) * 4;
            s.advance(ms * 1_000_000L, ms);
        }
        assertTrue(first.mutated, s.runtime().state());
        for (int frame = 0; frame < 500 && !second.mutated; frame++) {
            int ms = 27 + (frame % 5) * 4;
            s.advance(ms * 1_000_000L, ms);
        }
        assertTrue(second.mutated, s.runtime().state());
        assertTrue(first.mutated, "the first action must be retained when the second starts");
        second.failRollback = true;

        s.gui = true;
        s.present(100);
        assertEquals(List.of("second"), s.runtime().activeActionIds());
        assertFalse(first.mutated);
        assertTrue(second.mutated);
        s.advance(SECOND, 100);
        assertEquals(1, first.rollbacks);
        assertEquals(2, second.rollbacks);

        second.failRollback = false;
        s.advance(SECOND, 100);
        assertTrue(s.runtime().activeActionIds().isEmpty());
        assertFalse(second.mutated);
        assertEquals(3, second.rollbacks);
        assertEquals(15, s.warmup());
        s.gui = false;
        s.present(100);
        assertEmptyObservations(s);
        assertEquals(15, s.warmup());
    }

    @ParameterizedTest
    @EnumSource(Shutdown.class)
    void shutdownDisposesOnceAndReenableCreatesFreshRuntime(Shutdown cause) {
        Scenario s = new Scenario();
        s.activateOverride();
        var original = s.runtime();
        if (cause == Shutdown.DISPOSE) {
            s.gui = true;
            s.present(500);
        }
        for (int i = 0; i < 2; i++) {
            switch (cause) {
                case DISABLE -> { s.enabled = false; s.present(Double.NaN); }
                case UNLOAD -> { s.world = null; s.present(Double.NaN); }
                case DISPOSE -> s.lifecycle.shutdown();
            }
            assertNull(s.runtime());
        }
        assertEquals(1, s.action.rollbacks);
        assertEquals(1, s.retirements);
        assertFalse(s.action.mutated);
        assertEquals(LEARNING, s.learning);
        s.enabled = true;
        s.gui = false;
        s.world = new Object();
        s.present(Double.NaN);
        assertNotSame(original, s.runtime());
        assertEquals(15, s.warmup());
        assertEmptyObservations(s);
        assertEquals(LEARNING, s.runtime().snapshot());
    }

    @Test
    void shutdownRetainsFailedOwnershipAndRepeatsOnlyTheFailedReversal() {
        Scenario s = new Scenario();
        s.activateOverride();
        var original = s.runtime();
        s.action.failRollback = true;
        s.lifecycle.shutdown();
        assertSame(original, s.runtime());
        assertEquals(AdaptiveController.State.DEGRADED, original.controllerState());
        assertEquals(0, s.retirements);
        s.action.failRollback = false;
        s.lifecycle.shutdown();
        s.lifecycle.shutdown();
        assertNull(s.runtime());
        assertFalse(s.action.mutated);
        assertEquals(2, s.action.rollbacks);
        assertEquals(1, s.retirements);
    }

    @ParameterizedTest
    @CsvSource({
            "CONSERVATIVE,45,30,19,0,GPU_PRESSURE_SUSPECTED,true",
            "BALANCED,60,26,12,0,UNKNOWN,true",
            "PERFORMANCE,90,26,12,1,GPU_PRESSURE_SUSPECTED,true",
            "AGGRESSIVE,120,9,7,0,GPU_PRESSURE_SUSPECTED,false",
            "CUSTOM,30,32,18,0,UNKNOWN,false",
            "AGGRESSIVE,30,32,18,0,UNKNOWN,false",
            "UNKNOWN,0,26,12,0,UNKNOWN,true"
    })
    void effectiveTargetControlsExtractedStuttersBottleneckAndAction(String profile, int target, double frameMs,
            double gpuMs, double stutterRate, WorkloadClassifier.Kind classification, boolean applies) {
        Scenario s = new Scenario();
        s.settings = target > 0 ? settings(profile, target) : new CaieLifecycle.Settings(
                target, PerformanceProfile.fromNameOrTarget(profile, target), true, Map.of());
        s.source.gpu = gpuMs;
        s.present(frameMs);
        s.advance(WARMUP, frameMs);
        s.run(9, frameMs);
        assertEquals(stutterRate, s.runtime().stutterRate());
        assertTrue(s.runtime().classification().startsWith(classification + " "), s.runtime().classification());
        assertEquals(applies, s.action.mutated, s.runtime().lastDecisionExplanation());
        if (!applies) assertEquals("within target", s.runtime().lastDecisionExplanation());
    }

    @Test
    void targetChangeMovesAllThreeConsumersToTheNewBudget() {
        Scenario s = new Scenario();
        s.settings = settings("CUSTOM", 30);
        s.source.gpu = 18;
        s.present(32);
        s.advance(WARMUP, 32);
        s.run(7, 32);
        assertEquals(0, s.runtime().stutterRate());
        assertTrue(s.runtime().classification().startsWith("UNKNOWN "));
        assertEquals("within target", s.runtime().lastDecisionExplanation());

        s.settings = settings("CUSTOM", 120);
        s.present(Double.NaN);
        assertEmptyObservations(s);
        s.advance(WARMUP, 32);
        s.run(7, 32);
        assertEquals(1, s.runtime().stutterRate());
        assertTrue(s.runtime().classification().startsWith("GPU_PRESSURE_SUSPECTED "));
        assertTrue(s.action.mutated);
    }

    @Test
    void customLowTargetCanActBelowThirtyFpsUsingFullComparableWindows() {
        Scenario s = new Scenario();
        s.settings = settings("CUSTOM", 20);
        s.present(60);
        s.advance(WARMUP, 60);
        s.run(2, 60);
        assertTrue(Double.isNaN(s.runtime().latestMeanMs()), "two seconds at this pace cannot supply 60 samples");
        s.run(10, 60);
        assertEquals(60, s.runtime().latestMeanMs());
        assertTrue(s.action.mutated, s.runtime().lastDecisionExplanation());
    }

    @Test
    void resumedWindowsIgnoreGpuResultsIssuedBeforeTheInterruption() {
        Scenario s = new Scenario();
        s.source.gpu = 16;
        s.present(17);
        s.advance(WARMUP, 17);
        s.run(3, 17);
        assertTrue(s.runtime().classification().startsWith("GPU_PRESSURE_SUSPECTED "));

        s.refreshGpu = false;
        s.gui = true;
        s.present(100);
        s.gui = false;
        s.advance(SECOND, 100);
        s.run(3, 17);
        assertTrue(s.runtime().classification().startsWith("UNKNOWN "), s.runtime().classification());
        s.refreshGpu = true;
        s.run(3, 17);
        assertTrue(s.runtime().classification().startsWith("GPU_PRESSURE_SUSPECTED "));
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 10, 12, 15, 20, 30, 60, 74, 120, 150, 240})
    void steadyPacingSuppliesEligibleEvidenceWithoutLoweringTheSampleMinimum(int fps) {
        Scenario s = new Scenario();
        double frameMs = 1000.0 / fps;
        long frameNanos = Math.round(SECOND / (double) fps);
        s.present(Double.NaN);
        s.advance(WARMUP, frameMs);
        long firstSample = s.now;
        for (int i = 1; s.runtime().validObservations() == 0 && i <= fps * 15; i++) {
            if (i < AdaptiveController.MIN_WINDOW_SAMPLES) {
                assertFalse(s.action.mutated);
            }
            s.advance(frameNanos, frameMs);
        }
        assertEquals(1, s.runtime().validObservations(), s.runtime().state());
        assertEquals(0, s.runtime().rejectedObservations());
        assertTrue(s.runtime().latestSampleCount() >= AdaptiveController.MIN_WINDOW_SAMPLES);
        assertEquals(frameMs, s.runtime().latestMeanMs(), 1e-9);
        assertTrue(s.now - firstSample >= 2 * SECOND);
        assertTrue(s.now - firstSample <= Math.max(2 * SECOND, 59 * frameNanos) + frameNanos);
    }

    @Test
    void irregularLowRateWithMissingAndInvalidIntervalsCanRecover() {
        Scenario s = new Scenario();
        s.present(Double.NaN);
        s.advance(WARMUP, Double.NaN);
        for (int i = 0; i < 76; i++) {
            double frameMs = i % 2 == 0 ? 120 : 280;
            double interval = switch (i % 10) {
                case 0 -> Double.NaN;
                case 1 -> i % 3 == 0 ? Double.POSITIVE_INFINITY : -1;
                default -> frameMs;
            };
            s.advance(Math.round(frameMs * 1_000_000), interval);
        }
        assertEquals(1, s.runtime().validObservations(), s.runtime().state());
        assertEquals(60, s.runtime().latestSampleCount());
        assertEquals(200, s.runtime().latestMeanMs(), 1e-9);
        assertFalse(s.action.mutated, "one valid window cannot apply a trial");
        assertEquals(LEARNING, s.runtime().snapshot());
    }

    @Test
    void expiredWindowAndStallCannotQualifyOrChangeLearning() {
        Scenario s = new Scenario();
        s.present(Double.NaN);
        s.advance(WARMUP, Double.NaN);
        s.run(15, 400);
        s.advance(400_000_000L, 400);
        s.advance(400_000_000L, 400);
        assertEquals(0, s.runtime().validObservations());
        assertEquals(1, s.runtime().rejectedObservations());
        assertFalse(s.action.mutated);
        assertEmptyObservations(s);

        s.run(1, 200);
        s.advance(3 * SECOND, 3000);
        assertEquals(2, s.runtime().rejectedObservations());
        assertEmptyObservations(s);
        s.run(3, 1000.0 / 150);
        assertEquals(1, s.runtime().validObservations());
        assertEquals(1000.0 / 150, s.runtime().latestMeanMs(), 1e-9);
        assertEquals(LEARNING, s.runtime().snapshot());
    }

    @Test
    void oneFpsExpiresSafelyAndHudDistinguishesCurrentObservationFromPreviousDecision() {
        Scenario s = new Scenario();
        s.present(Double.NaN);
        s.advance(WARMUP, Double.NaN);
        s.run(33, 1000);
        assertEquals(0, s.runtime().validObservations());
        assertTrue(s.runtime().rejectedObservations() >= 1);
        assertFalse(s.action.mutated);
        assertTrue(Double.isNaN(s.runtime().latestMeanMs()));
        s.gui = true;
        s.present(1000);
        s.gui = false;
        s.present(1000);
        s.run(3, 10);
        assertTrue(s.runtime().hudDetails().contains("last decision observation suspended"));
        assertFalse(s.runtime().hudDetails().contains("last reversal observation suspended"));
        assertTrue(s.runtime().hudDetails().contains("age "));
        assertEquals(10, s.runtime().latestMeanMs());
    }

    @Test
    void warmupHudNeverEmitsBareUnknownWorkloadLine() {
        Scenario s = new Scenario();
        s.present(Double.NaN);
        s.advance(WARMUP / 3, Double.NaN);
        String hud = s.runtime().hudDetails();
        for (String line : hud.split("\\n")) {
            assertNotEquals("unknown", line.trim(), "HUD must not emit a bare 'unknown' line during warmup");
        }
        assertTrue(hud.contains("Workload collecting baseline"), "Expected labelled warmup placeholder");
        assertTrue(hud.contains("frames 0/60"), "Expected live window progress counter");
    }

    @Test
    void camlWindowModeUnlocksSustainedChaosWhileSingleFrameSpikeRemainsVetoed() {
        var engine = new com.soumyajit.compilium.ml.CamlEngine();
        engine.setTargetBudgetMs(1000.0 / 60.0);
        var out = new com.soumyajit.compilium.ml.CamlPrediction();
        // Warm up baseline at ~10ms, low entities/particles
        for (int i = 0; i < 60; i++) {
            assertTrue(engine.observeAndPredict(10.0, 10.0, 1.0, 0.0, 0.05, 0.05, false, 0.25, 0.0, false, 0.0, out));
        }
        // Single isolated 200ms GC spike with normal workload must remain flagged as outlier
        assertTrue(engine.observeAndPredict(200.0, 10.0, 190.0, 0.0, 0.05, 0.05, false, 0.30, 50.0, false, 0.0, out));
        assertTrue(out.isOutlier(), "Single isolated GC spike must still be vetoed as outlier");

        // Sustained multi-second TNT chaos delivered as an aggregated window (60+ samples)
        // must unlock immediately rather than deadlocking for 3 full windows (18-45s at 4-18 FPS).
        assertTrue(engine.observeWindowAndPredict(137.7, 112.4, 250.0, 0.0, 1.0, 1.0, false, 0.35, 0.0, true, 0.0, out));
        assertFalse(out.isOutlier(), "Aggregated chaos window with exogenous shift must unlock outlier veto");
    }

    @Test
    void backwardsClockDoesNotExtendWarmupOrQualifyAPartialWindow() {
        Scenario s = new Scenario();
        s.present(Double.NaN);
        s.advance(-SECOND, 20);
        assertEquals(15, s.lifecycle.warmupRemainingSeconds(s.now));
        s.advance(WARMUP + SECOND, 20);
        s.run(1, 20);
        s.advance(-1, 20);
        assertEquals(1, s.runtime().rejectedObservations());
        assertEquals(0, s.runtime().validObservations());
        assertEmptyObservations(s);
    }

    @ParameterizedTest
    @CsvSource({
            "2, 0, 0, ABSENT, CPU_PRESSURE_SUSPECTED",
            "24, 0, 0, SHADERS_DISABLED, GPU_PRESSURE_SUSPECTED",
            "24, 100, 5, SHADERS_ENABLED, GPU_PRESSURE_SUSPECTED",
            "NaN, 350, 0, ABSENT, HIGH_ENTITY_COUNT",
            "NaN, 0, 5, ABSENT, HIGH_PARTICLE_ACTIVITY",
            "NaN, 0, 0, SHADERS_ENABLED, SHADERS_WITH_SLOW_FRAMES"
    })
    void productionReplayClassifiesComparableWindows(double gpuMs, int entities, int particlesPerFrame,
                                                       OculusState shaders, WorkloadClassifier.Kind expected) {
        Scenario s = new Scenario();
        s.settings = settings("BALANCED", 150);
        s.shaders = shaders;
        s.source.gpu = gpuMs;
        s.source.entities = entities;
        s.present(Double.NaN);
        s.advance(WARMUP, 25);
        for (int frame = 0; frame < 80; frame++) {
            s.source.particles += particlesPerFrame;
            s.advance(25_000_000L, 25);
        }
        assertEquals(1, s.runtime().validObservations());
        assertEquals(0, s.runtime().rejectedObservations());
        assertTrue(s.runtime().classification().startsWith(expected + " "), s.runtime().classification());
        assertEquals(0, s.action.applies);
        assertEquals(LEARNING, s.runtime().snapshot());
    }

    private static void assertEmptyObservations(Scenario s) {
        assertEquals(0, s.runtime().latestSampleCount(), "previous frame telemetry must be invalidated");
        assertTrue(Double.isNaN(s.runtime().latestMeanMs()));
        assertTrue(Double.isNaN(s.runtime().stutterRate()));
        assertTrue(s.runtime().classification().startsWith("UNKNOWN "));
        assertTrue(Double.isNaN(s.predictor.predictedFrameMs()), "old frame forecast must be invalidated");
    }

    private static CaieLifecycle.Settings settings(String profile, int target) {
        return settings(profile, target, Map.of());
    }

    private static CaieLifecycle.Settings settings(String profile, int target, Map<String, Object> properties) {
        Map<String, Object> values = new java.util.HashMap<>(properties);
        values.put("general.profile", profile);
        values.put("adaptive.targetFps", target);
        values.put("adaptive.allowDiagnosticThrottling", true);
        return CaieLifecycle.Settings.from(CompiliumConfigSnapshot.validated(
                CompiliumConfigSnapshot.defaults().schemaVersion(), 1, values, Map.of()));
    }

    private static final class Scenario {
        final Change action = new Change("action");
        final Source source = new Source();
        final AdaptiveEngine predictor = new AdaptiveEngine();
        final CaieLifecycle lifecycle;
        long now = 10 * SECOND;
        Map<String, AdaptiveController.Estimate> learning = LEARNING;
        int retirements;
        Object world = new Object();
        String dimension = "overworld";
        OculusState shaders = OculusState.SHADERS_DISABLED;
        int pipelineGeneration;
        CaieLifecycle.Settings settings = settings("BALANCED", 60);
        boolean learningReady = true;
        boolean refreshGpu = true;
        boolean enabled = true, rendered = true, player = true, gui, overlay, focused = true, limited, paused;

        Scenario(AdaptiveController.Action... actions) {
            lifecycle = new CaieLifecycle(() -> now, settings -> {
                var runtime = new DiagnosticAdaptiveRuntime(predictor, settings, source, () -> now,
                        actions.length == 0 ? List.of(action) : List.of(actions));
                runtime.restore(learning);
                return runtime;
            }, retired -> {
                assertTrue(retired.activeActionIds().isEmpty());
                learning = retired.snapshot();
                retirements++;
            });
        }

        DiagnosticAdaptiveRuntime runtime() { return lifecycle.runtime(); }
        long warmup() { return lifecycle.warmupRemainingSeconds(now); }

        void present(double intervalMs) {
            if (refreshGpu) source.gpuIssuedAt = now - 1;
            lifecycle.present(new CaieLifecycle.Context(world, dimension, shaders, pipelineGeneration, settings,
                    enabled, rendered, paused, player, gui, overlay, focused, limited), intervalMs, learningReady);
        }

        void advance(long nanos, double intervalMs) {
            now += nanos;
            present(intervalMs);
        }

        void run(int seconds, double intervalMs) {
            long frameNanos = (long) (intervalMs * 1_000_000L);
            for (long duration = 0; duration + frameNanos <= seconds * SECOND; duration += frameNanos) {
                advance(frameNanos, intervalMs);
            }
        }

        void activateOverride() {
            present(35);
            advance(WARMUP, 35);
            run(7, 35);
            assertTrue(action.mutated, runtime().state());
        }

        void interrupt(Interruption kind, boolean interrupted) {
            switch (kind) {
                case GUI -> gui = interrupted;
                case FOCUS -> focused = !interrupted;
                case BOTH -> { gui = interrupted; focused = !interrupted; }
                case FRAME_CAP -> limited = interrupted;
                case NO_RENDER -> rendered = !interrupted;
                case PLAYER_MISSING -> player = !interrupted;
                case OVERLAY -> overlay = interrupted;
                case PAUSE -> paused = interrupted;
            }
        }
    }

    private static final class Change implements AdaptiveController.Action {
        private final String id;
        boolean mutated, failRollback;
        int applies, rollbacks;

        Change(String id) { this.id = id; }
        public String id() { return id; }
        public double qualityCost() { return 0; }
        public boolean permitted() { return true; }
        public boolean apply() {
            mutated = true;
            applies++;
            return true;
        }
        public void rollback() {
            rollbacks++;
            if (failRollback) throw new IllegalStateException("simulated setting failure");
            mutated = false;
        }
    }

    private static final class ParticleSettings implements ParticleAdaptiveAction.Runtime {
        int manual = 200, temporary = -1, clears;
        long version;

        int effectiveBudget() { return temporary < 0 ? manual : temporary; }
        public boolean authorized() { return true; }
        public boolean pressure() { return true; }
        public int baselineBudget() { return manual; }
        public int minimumBudget() { return 64; }
        public long settingsVersion() { return version; }
        public void applyTemporaryBudget(int budget) { temporary = budget; }
        public void clearTemporaryBudget() { temporary = -1; clears++; }
    }

    private static final class Source implements DiagnosticAdaptiveRuntime.ObservationSource {
        double gpu = Double.NaN;
        long gpuIssuedAt;
        int entities;
        long particles;
        public double x() { return 0; }
        public double y() { return 0; }
        public double z() { return 0; }
        public float yaw() { return 0; }
        public float pitch() { return 0; }
        public int entityCount() { return entities; }
        public long particleAttempts() { return particles; }
        public int particleBudget() { return 128; }
        public long ambientAttempts() { return 0; }
        public long gcCount() { return 0; }
        public double heapFraction() { return 0.25; }
        public double gpuMs() { return gpu; }
        public boolean gpuFreshSince(long windowStart) {
            return Double.isFinite(gpu) && gpuIssuedAt - windowStart >= 0;
        }
    }
}
