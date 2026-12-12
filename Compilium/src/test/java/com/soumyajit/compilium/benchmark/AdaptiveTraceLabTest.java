package com.soumyajit.compilium.benchmark;

import com.soumyajit.compilium.config.PerformanceProfile;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdaptiveTraceLabTest {
    @Test void replayIsDeterministicAndRestoresAction() {
        double[] base = new double[90], effect = new double[90];
        boolean[] dirty = new boolean[90], allowed = new boolean[90];
        Arrays.fill(base, 26); Arrays.fill(effect, 4); Arrays.fill(allowed, true);
        var a = AdaptiveTraceLab.replay(base, effect, dirty, allowed, AdaptiveTraceLab.Policy.SIM_MOVEMENT, 3);
        var b = AdaptiveTraceLab.replay(base, effect, dirty, allowed, AdaptiveTraceLab.Policy.SIM_MOVEMENT, 3);
        assertEquals(a, b); assertTrue(a.learned() > 0); assertTrue(a.activeWindows() > 0);
        assertEquals(0, a.switches() % 2);
    }

    @Test void movementAwareDev6OperatesUnderOrdinaryCameraMotion() {
        double[] base = new double[120], effect = new double[120], motion = new double[120];
        boolean[] dirty = new boolean[120], allowed = new boolean[120];
        Arrays.fill(base, 26); Arrays.fill(effect, 4); Arrays.fill(allowed, true);
        for (int i = 0; i < 120; i++) motion[i] = (i % 4 == 0) ? 0.85 : 1.0;

        var dev5 = AdaptiveTraceLab.replay(base, effect, dirty, allowed, motion, AdaptiveTraceLab.Policy.SIM_STATIONARY, 7);
        var dev6 = AdaptiveTraceLab.replay(base, effect, dirty, allowed, motion, AdaptiveTraceLab.Policy.SIM_MOVEMENT, 7);
        assertTrue(dev6.activeWindows() > dev5.activeWindows());
        assertTrue(dev6.meanMs() < dev5.meanMs());
    }

    @Test void harmfulActionIsRejectedAndMismatchedTracesFail() {
        double[] base = new double[60], effect = new double[60];
        boolean[] dirty = new boolean[60], allowed = new boolean[60];
        Arrays.fill(base, 26); Arrays.fill(effect, -4); Arrays.fill(allowed, true);
        var r = AdaptiveTraceLab.replay(base, effect, dirty, allowed, AdaptiveTraceLab.Policy.SIM_MOVEMENT, 4);
        assertTrue(r.learned() > 0); assertTrue(r.activeWindows() < 30);
        assertThrows(IllegalArgumentException.class, () -> AdaptiveTraceLab.replay(base, new double[1], dirty, allowed, AdaptiveTraceLab.Policy.NONE, 1));
    }

    @Test void dev8ReplayUsesForecasterAndIsDeterministic() {
        double[] base = new double[120], effect = new double[120], motion = new double[120];
        boolean[] dirty = new boolean[120], allowed = new boolean[120];
        Arrays.fill(base, 26); Arrays.fill(effect, 4); Arrays.fill(allowed, true);
        for (int i = 0; i < 120; i++) motion[i] = (i % 5 == 0) ? 0.85 : 1.0;

        var none = AdaptiveTraceLab.replay(base, effect, dirty, allowed, motion, AdaptiveTraceLab.Policy.NONE, 17L);
        var dev8a = AdaptiveTraceLab.replay(base, effect, dirty, allowed, motion, AdaptiveTraceLab.Policy.SIM_FORECAST, 17L);
        var dev8b = AdaptiveTraceLab.replay(base, effect, dirty, allowed, motion, AdaptiveTraceLab.Policy.SIM_FORECAST, 17L);

        assertEquals(dev8a, dev8b);
        assertEquals(0, none.switches());
        assertEquals(0, none.activeWindows());
        assertTrue(dev8a.learned() > 0);
        assertTrue(dev8a.activeWindows() > 0);
        assertTrue(dev8a.meanMs() < none.meanMs());
        assertEquals(0, dev8a.switches() % 2);
    }

    @Test void policyComparisonAcrossNoneStaticThresholdDev7AndDev8() {
        var ordinary = AdaptiveTraceLab.ordinaryGameplay();
        var noneOrd = AdaptiveTraceLab.evaluateScenario(ordinary, AdaptiveTraceLab.Policy.NONE, 42L);
        var staticOrd = AdaptiveTraceLab.evaluateScenario(ordinary, AdaptiveTraceLab.Policy.STATIC, 42L);
        var dev7Ord = AdaptiveTraceLab.evaluateScenario(ordinary, AdaptiveTraceLab.Policy.SIM_CONTEXTUAL, 42L);
        var dev8Ord = AdaptiveTraceLab.evaluateScenario(ordinary, AdaptiveTraceLab.Policy.SIM_FORECAST, 42L);

        assertEquals(0, noneOrd.activeWindows());
        assertEquals(0.0, noneOrd.cumulativeQualityCost());
        assertTrue(staticOrd.cumulativeQualityCost() > dev7Ord.cumulativeQualityCost());
        assertTrue(staticOrd.cumulativeQualityCost() > dev8Ord.cumulativeQualityCost());
        assertTrue(staticOrd.incorrectInterventions() > dev8Ord.incorrectInterventions());

        var burst = AdaptiveTraceLab.multiActionBurstLoad();
        var noneBurst = AdaptiveTraceLab.evaluateScenario(burst, AdaptiveTraceLab.Policy.NONE, 42L);
        var threshBurst = AdaptiveTraceLab.evaluateScenario(burst, AdaptiveTraceLab.Policy.THRESHOLD, 42L);
        var dev7Burst = AdaptiveTraceLab.evaluateScenario(burst, AdaptiveTraceLab.Policy.SIM_CONTEXTUAL, 42L);
        var dev8Burst = AdaptiveTraceLab.evaluateScenario(burst, AdaptiveTraceLab.Policy.SIM_FORECAST, 42L);

        assertTrue(threshBurst.meanMs() < noneBurst.meanMs());
        assertTrue(dev7Burst.meanMs() < noneBurst.meanMs());
        assertTrue(dev8Burst.meanMs() < noneBurst.meanMs());
        assertTrue(dev7Burst.learned() > 0);
        assertTrue(dev8Burst.learned() > 0);
    }

    @Test void allTenScenariosAndMultiSeedEvaluationProduceValidMetrics() {
        List<AdaptiveTraceLab.ScenarioSpec> scenarios = AdaptiveTraceLab.allScenarios();
        assertEquals(10, scenarios.size());
        long devCount = scenarios.stream().filter(s -> !s.heldOut()).count();
        long heldOutCount = scenarios.stream().filter(AdaptiveTraceLab.ScenarioSpec::heldOut).count();
        assertEquals(5, devCount);
        assertEquals(5, heldOutCount);

        long[] seeds = {17L, 42L, 99L};
        var regimeScenario = AdaptiveTraceLab.suddenRegimeChange();
        for (long seed : seeds) {
            for (AdaptiveTraceLab.Policy policy : List.of(
                    AdaptiveTraceLab.Policy.NONE,
                    AdaptiveTraceLab.Policy.STATIC,
                    AdaptiveTraceLab.Policy.THRESHOLD,
                    AdaptiveTraceLab.Policy.SIM_CONTEXTUAL,
                    AdaptiveTraceLab.Policy.SIM_FORECAST)) {
                var res = AdaptiveTraceLab.evaluateScenario(regimeScenario, policy, seed);
                assertTrue(Double.isFinite(res.meanMs()) && res.meanMs() > 0.0);
                assertTrue(Double.isFinite(res.p95Ms()) && res.p95Ms() >= res.meanMs());
                assertTrue(Double.isFinite(res.p99Ms()) && res.p99Ms() >= res.p95Ms());
                assertTrue(res.stutterCount() >= 0);
                assertTrue(res.computeMicrosPerTick() >= 0.0);
                assertEquals(0, res.switches() % 2);
            }
        }
    }

    @Test void qualityMatchedFrontierCoversAllFrontierPoliciesAndBudgets() {
        List<AdaptiveTraceLab.ScenarioSpec> subset = List.of(
                AdaptiveTraceLab.ordinaryGameplay(),
                AdaptiveTraceLab.multiActionBurstLoad()
        );
        long[] seeds = {17L, 42L, 99L};
        List<AdaptiveTraceLab.FrontierPoint> frontier = AdaptiveTraceLab.qualityMatchedFrontier(subset, seeds);

        Set<AdaptiveTraceLab.Policy> expectedPolicies = EnumSet.of(
                AdaptiveTraceLab.Policy.STATIC,
                AdaptiveTraceLab.Policy.THRESHOLD,
                AdaptiveTraceLab.Policy.SIM_MOVEMENT,
                AdaptiveTraceLab.Policy.SIM_CONTEXTUAL,
                AdaptiveTraceLab.Policy.SIM_FORECAST
        );
        Set<PerformanceProfile> expectedProfiles = EnumSet.of(
                PerformanceProfile.BALANCED,
                PerformanceProfile.PERFORMANCE,
                PerformanceProfile.AGGRESSIVE
        );

        assertEquals(expectedPolicies.size() * expectedProfiles.size(), frontier.size());
        assertEquals(expectedPolicies, frontier.stream().map(AdaptiveTraceLab.FrontierPoint::policy).collect(Collectors.toSet()));
        assertEquals(expectedProfiles, frontier.stream().map(AdaptiveTraceLab.FrontierPoint::profile).collect(Collectors.toSet()));

        for (AdaptiveTraceLab.FrontierPoint fp : frontier) {
            assertTrue(Double.isFinite(fp.avgMeanGainMs()));
            assertTrue(Double.isFinite(fp.avgP95GainMs()));
            assertTrue(Double.isFinite(fp.totalQualityCost()) && fp.totalQualityCost() >= 0.0);
            assertTrue(Double.isFinite(fp.gainPerQualityUnit()));
            assertTrue(Double.isFinite(fp.meanQScore()));
        }

        var perfDev8 = frontier.stream()
                .filter(f -> f.profile() == PerformanceProfile.PERFORMANCE && f.policy() == AdaptiveTraceLab.Policy.SIM_FORECAST)
                .findFirst().orElseThrow();
        var perfStatic = frontier.stream()
                .filter(f -> f.profile() == PerformanceProfile.PERFORMANCE && f.policy() == AdaptiveTraceLab.Policy.STATIC)
                .findFirst().orElseThrow();
        assertTrue(perfDev8.avgMeanGainMs() > 0.0);
        assertTrue(perfDev8.gainPerQualityUnit() > perfStatic.gainPerQualityUnit());
    }
}
