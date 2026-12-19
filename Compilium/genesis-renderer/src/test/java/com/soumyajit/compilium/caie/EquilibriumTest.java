package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.diagnostics.FrameTimeRecorder;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class EquilibriumTest {
    static class Action implements AdaptiveController.Action {
        boolean on;
        int applied;
        public String id() { return "trial"; }
        public boolean permitted() { return true; }
        public double qualityCost() { return 0; }
        public boolean apply() { applied++; return on = true; }
        public void rollback() { assertTrue(on); on = false; }
    }
    final Action a = new Action();
    final AdaptiveController c = new AdaptiveController(List.of(a), 1000.0/150, PerformanceProfile.AGGRESSIVE);
    long time;
    EquilibriumTest() { c.enableLivePolicy(); c.setSettlingNanos(2_000_000_000L); }
    void tick(double ms, String bucket, boolean gc) {
        long start = time;
        time += 2_000_000_000L;
        c.tick(new AdaptiveController.Window(bucket, ms, 100, start, time, false, gc, false, false), time);
    }
    void tick(double ms) { tick(ms, "same", false); }

    @Test void rapidContaminationCannotLoopOrTrain() {
        for (int i=0;i<300;i++) tick(16, "same", a.on);
        assertEquals(3, a.applied);
        assertFalse(a.on);
        assertEquals(3,c.rollbackCount());
        assertTrue(c.snapshot().isEmpty());
        tick(30,"other",false); tick(30,"other",false); tick(30,"other",false);
        assertTrue(a.on);
    }
    @Test void discardSettlingThenRetainRealGain() {
        tick(16); tick(16); tick(70,"same",true);
        assertTrue(a.on);
        assertEquals(1,c.settlingWindowsSkipped());
        tick(11); tick(11);
        assertEquals(AdaptiveController.State.RETAINED,c.state());
        tick(11,"new",false);
        assertFalse(a.on);
    }
    @Test void contextShiftDuringTrialCannotEarnReward() {
        tick(16); tick(16); tick(10,"new",false);
        assertFalse(a.on);
        assertTrue(c.snapshot().isEmpty());
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(doubles={16,20,15.9})
    void noiseHarmAndIneffectiveTrialsAreRejected(double ms) {
            tick(16); tick(16); tick(16); tick(ms); tick(ms);
            assertFalse(a.on);
            assertEquals(1,c.rejectedCount());
            for(int i=0;i<40;i++) tick(16);
            assertEquals(1,a.applied);
    }
    @Test void fallbackRequiresCleanDwellAndNeverRecoversModelFault() {
        var safety = new CaieSafetySupervisor();
        for(int i=1;i<=4;i++) safety.observeActionTransition(i);
        assertTrue(safety.isTripped());
        assertFalse(safety.recoverOscillation(59_000_000_000L,true));
        assertFalse(safety.recoverOscillation(61_000_000_000L,false));
        assertTrue(safety.recoverOscillation(61_000_000_000L,true));
        safety.observeModelState(false);
        assertFalse(safety.recoverOscillation(180_000_000_000L,true));
    }
    @Test void wrappedTimeWindowMatchesLinearOracle() {
        var r = new FrameTimeRecorder(37);
        var stamps = new java.util.ArrayList<Long>();
        long now = 0;
        r.recordNanos(0);
        double[] dest = new double[17];
        for(int i=1;i<500;i++) {
            now += (1+i%9)*20_000_000L;
            stamps.add(now);
            r.recordNanos(now);
            long cutoff = now - 1_000_000_000L;
            int n = r.copyWithinSeconds(1, now, dest);
            assertEquals(Math.min(17, stamps.stream().filter(x -> x>=cutoff).count()), n);
            for(int j=0;j<n;j++) assertEquals((1+(i-n+1+j)%9)*20.0,dest[j]);
        }
    }
}
