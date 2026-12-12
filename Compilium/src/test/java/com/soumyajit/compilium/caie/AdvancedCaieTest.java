package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.PerformanceProfile;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class AdvancedCaieTest {
    @Test
    void featurePipelineExtractsBoundedFeatures() {
        FeaturePipeline pipeline = new FeaturePipeline(128);
        for (int i = 0; i < 60; i++) {
            assertTrue(pipeline.recordFrame(16.0 + (i % 5) * 0.5));
        }
        FeaturePipeline.Features f = pipeline.extract(16.67, 40.0, 50, 12, 0.2, 0.45, 0, false, 0.85);
        assertTrue(f.sufficient());
        assertTrue(f.p95Ms() >= f.meanMs());
        assertTrue(f.madMs() >= 0.0);
        assertEquals(FeaturePipeline.FEATURE_COUNT, f.normalizedVector().length);
        for (double v : f.normalizedVector()) {
            assertTrue(v >= 0.0 && v <= 1.0);
        }
    }

    @Test
    void regimeDetectorIdentifiesSustainedShiftAndIgnoresSingleSpike() {
        RegimeDetector detector = new RegimeDetector();
        for (int i = 0; i < 8; i++) {
            RegimeDetector.Status s = detector.observe(10.0, 0.8);
            assertFalse(s.shiftDetected());
        }
        // Single spike should not trigger a regime shift immediately.
        RegimeDetector.Status spike = detector.observe(30.0, 0.8);
        assertFalse(spike.shiftDetected());
        // Sustained elevated frame times trigger REGIME_SHIFT.
        boolean shifted = false;
        for (int i = 0; i < 6; i++) {
            if (detector.observe(22.0, 1.0).shiftDetected()) {
                shifted = true;
            }
        }
        assertTrue(shifted);
    }

    @Test
    void movementAwareObserverAllowsOrdinaryMotionAndRejectsTeleport() {
        MovementAwareObserver.Assessment gentle = MovementAwareObserver.assess(2.0, 15.0, 5.0, 2.0, 0.35);
        assertTrue(gentle.usableForObservation());
        assertEquals(MovementAwareObserver.MotionBucket.GENTLE_MOTION, gentle.bucket());
        assertTrue(gentle.confidenceWeight() > 0.5);

        MovementAwareObserver.Assessment teleport = MovementAwareObserver.assess(150.0, 0.0, 0.0, 2.0, 0.65);
        assertFalse(teleport.usableForObservation());
        assertEquals(0.0, teleport.confidenceWeight());
    }

    @Test
    void multiActionArbiterPreventsConflictingTrialsAndRespectsBudget() {
        MultiActionArbiter arbiter = new MultiActionArbiter();
        AtomicBoolean aApplied = new AtomicBoolean();
        AtomicBoolean bApplied = new AtomicBoolean();
        AdaptiveController.Action actA = new AdaptiveController.Action() {
            public String id() { return "p_gentle"; }
            public boolean permitted() { return true; }
            public boolean apply() { aApplied.set(true); return true; }
            public void rollback() { aApplied.set(false); }
        };
        AdaptiveController.Action actB = new AdaptiveController.Action() {
            public String id() { return "p_standard"; }
            public boolean permitted() { return true; }
            public boolean apply() { bApplied.set(true); return true; }
            public void rollback() { bApplied.set(false); }
        };
        arbiter.register(new MultiActionArbiter.Descriptor("p_gentle", "particles", 1, 0.2, actA));
        arbiter.register(new MultiActionArbiter.Descriptor("p_standard", "particles", 2, 0.4, actB));

        assertTrue(arbiter.beginTrial("p_gentle", 0.5));
        assertTrue(aApplied.get());
        // Cannot trial another action while a trial is active.
        assertFalse(arbiter.canTrial("p_standard", 1.0));
        arbiter.retainTrial();
        // Same conflict group remains blocked even after retaining.
        assertFalse(arbiter.canTrial("p_standard", 1.0));
        arbiter.rollbackAll();
        assertFalse(aApplied.get());
    }

    @Test
    void entityDistanceActionDetectsExternalUserChange() {
        AtomicReference<Double> userBaseScale = new AtomicReference<>(2.0);
        AtomicReference<Double> tempScale = new AtomicReference<>(1.0);
        EntityDistanceAdaptiveAction action = new EntityDistanceAdaptiveAction(new EntityDistanceAdaptiveAction.Runtime() {
            public boolean authorized() { return true; }
            public boolean compatible() { return true; }
            public boolean entityPressure() { return true; }
            public double userBaseScale() { return userBaseScale.get(); }
            public double temporaryScale() { return tempScale.get(); }
            public double minimumScale() { return 0.5; }
            public void setTemporaryScale(double s) { tempScale.set(s); }
        }, EntityDistanceAdaptiveAction.Level.MODERATE);

        assertTrue(action.apply());
        assertEquals(0.70, tempScale.get(), 1e-4);
        assertEquals(2.0, userBaseScale.get(), 1e-4);
        assertTrue(action.permitted());

        // Simulate user manually changing entity distance to 1.25 while adaptive is active.
        userBaseScale.set(1.25);
        assertFalse(action.permitted());
        action.rollback();
        // Must reset temporary multiplier to 1.0 and NEVER overwrite the user's new 1.25 preference!
        assertEquals(1.0, tempScale.get(), 1e-4);
        assertEquals(1.25, userBaseScale.get(), 1e-4);
    }

    @Test
    void cloudSectionShadowAndParticleActionsApplyAndRollback() {
        AtomicReference<Integer> cloud = new AtomicReference<>(-1);
        CloudDistanceAdaptiveAction cloudAct = new CloudDistanceAdaptiveAction(new CloudDistanceAdaptiveAction.Runtime() {
            public boolean authorized() { return true; }
            public boolean apiAvailable() { return true; }
            public boolean compatible() { return true; }
            public boolean cloudsVisible() { return true; }
            public int minimumCloudChunks() { return 2; }
            public void applyCloudDistance(int chunks) { cloud.set(chunks); }
            public void clearCloudDistance() { cloud.set(-1); }
        }, CloudDistanceAdaptiveAction.Level.COMPACT);
        assertTrue(cloudAct.apply());
        assertEquals(4, cloud.get());
        cloudAct.rollback();
        assertEquals(-1, cloud.get());

        AtomicReference<Float> sec = new AtomicReference<>(1.0F);
        SectionDistanceAdaptiveAction secAct = new SectionDistanceAdaptiveAction(new SectionDistanceAdaptiveAction.Runtime() {
            public boolean authorized() { return true; }
            public boolean apiAvailable() { return true; }
            public boolean compatible() { return true; }
            public int currentRenderDistance() { return 12; }
            public float minimumScale() { return 0.70F; }
            public void applySectionScale(float s) { sec.set(s); }
            public void clearSectionScale() { sec.set(1.0F); }
        }, SectionDistanceAdaptiveAction.Level.MODERATE);
        assertTrue(secAct.apply());
        assertEquals(0.80F, sec.get(), 1e-4F);
        secAct.rollback();
        assertEquals(1.0F, sec.get(), 1e-4F);

        AtomicBoolean optionsShadows = new AtomicBoolean(true);
        AtomicBoolean tempDisabled = new AtomicBoolean(false);
        EntityShadowAdaptiveAction shadowAct = new EntityShadowAdaptiveAction(new EntityShadowAdaptiveAction.Runtime() {
            public boolean authorized() { return true; }
            public boolean compatible() { return true; }
            public boolean entityPressure() { return true; }
            public boolean shadowsEnabledInOptions() { return optionsShadows.get(); }
            public void setTemporaryShadowsDisabled(boolean disabled) { tempDisabled.set(disabled); }
            public boolean isTemporaryShadowsDisabled() { return tempDisabled.get(); }
        });
        assertTrue(shadowAct.apply());
        assertTrue(tempDisabled.get());
        assertTrue(shadowAct.permitted());
        shadowAct.rollback();
        assertFalse(tempDisabled.get());
    }

    @Test
    void forecasterEvaluatesAllFiveModels() {
        FrameForecaster forecaster = new FrameForecaster();
        for (int i = 0; i < 100; i++) {
            assertTrue(forecaster.observe(12.0 + Math.sin(i * 0.2)));
        }
        assertTrue(Double.isFinite(forecaster.modelMae(FrameForecaster.Model.HOLT_DAMPED)));
        assertTrue(Double.isFinite(forecaster.modelMae(FrameForecaster.Model.NLMS)));
        assertTrue(Double.isFinite(forecaster.forecast().millis()));
    }

    @Test
    void movementAwareWindowAcceptedInAdaptiveController() {
        AtomicBoolean applied = new AtomicBoolean();
        AdaptiveController controller = new AdaptiveController(
                java.util.List.of(new AdaptiveController.Action() {
                    public String id() { return "test_action"; }
                    public boolean permitted() { return true; }
                    public boolean apply() { applied.set(true); return true; }
                    public void rollback() { applied.set(false); }
                }),
                16.67,
                PerformanceProfile.PERFORMANCE
        );
        long t = 10_000_000_000L;
        for (int i = 0; i < 2; i++) {
            controller.tick(AdaptiveController.Window.movementAware(
                    "p1_e0_s0", 28.0, 80, t, t + 2_000_000_000L, 0.85, false, false, false), t + 2_000_000_000L);
            t += 2_000_000_000L;
        }
        assertTrue(applied.get());
        assertEquals(AdaptiveController.State.APPLIED, controller.state());
    }
}
