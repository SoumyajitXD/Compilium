package com.soumyajit.compilium.benchmark;

import com.soumyajit.compilium.benchmark.FourPolicyReplayLab.ExecutionMode;
import com.soumyajit.compilium.benchmark.FourPolicyReplayLab.Policy;
import com.soumyajit.compilium.benchmark.FourPolicyReplayLab.ReplayReport;
import com.soumyajit.compilium.benchmark.FourPolicyReplayLab.RunMetrics;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class FourPolicyReplayTest {

    @Test
    void allTenScenariosRunDeterministicallyAcrossAllFourPolicies() throws Exception {
        Path dev10Dir = FourPolicyReplayLab.resolveDev10ClassesDir();
        assertTrue(Files.isDirectory(dev10Dir), "Compiled dev.10 classes dir must exist: " + dev10Dir);

        ReplayReport reportA = FourPolicyReplayLab.runAll(dev10Dir);
        ReplayReport reportB = FourPolicyReplayLab.runAll(dev10Dir);

        assertEquals(40, reportA.closedLoopResults().size());
        assertEquals(40, reportA.openLoopResults().size());
        assertEquals(reportA.closedLoopResults().size(), reportB.closedLoopResults().size());

        for (int i = 0; i < reportA.closedLoopResults().size(); i++) {
            RunMetrics a = reportA.closedLoopResults().get(i);
            RunMetrics b = reportB.closedLoopResults().get(i);
            assertEquals(a.policy(), b.policy());
            assertEquals(a.scenario(), b.scenario());
            assertEquals(a.selectedActions(), b.selectedActions());
            assertEquals(a.totalApplyCount(), b.totalApplyCount());
            assertEquals(a.totalRollbackCount(), b.totalRollbackCount());
            assertEquals(a.meanMs(), b.meanMs(), 1e-6);
            assertEquals(a.cumulativeQualityCost(), b.cumulativeQualityCost(), 1e-6);
        }
    }

    @Test
    void dev12EnforcesCompatibilityProtectedSettingsAndQualityRestoration() throws Exception {
        Path dev10Dir = FourPolicyReplayLab.resolveDev10ClassesDir();
        ReplayReport report = FourPolicyReplayLab.runAll(dev10Dir);

        RunMetrics noneDeficit = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.NONE, "sustained_deficit");
        RunMetrics dev12Deficit = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "sustained_deficit");
        assertEquals(0, noneDeficit.activeWindows());
        assertEquals(0.0D, noneDeficit.cumulativeQualityCost());
        assertTrue(dev12Deficit.activeWindows() > 0);
        assertTrue(dev12Deficit.meanMs() < noneDeficit.meanMs());

        RunMetrics dev12Stable = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "stable_rendering");
        assertEquals(0, dev12Stable.totalApplyCount());
        assertEquals(0.0D, dev12Stable.cumulativeQualityCost());

        RunMetrics dev12Stalls = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "temporary_stalls");
        assertEquals(0, dev12Stalls.totalApplyCount());

        RunMetrics dev12Shaders = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "shader_transitions");
        assertEquals(0, dev12Shaders.compatibilityViolations());

        RunMetrics dev12Protected = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "user_protected_settings");
        assertEquals(0, dev12Protected.protectedSettingViolations());

        RunMetrics dev12Restore = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "quality_restoration");
        assertTrue(dev12Restore.rollbackCorrectness());

        RunMetrics dev12Camera = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "camera_movement");
        assertTrue(dev12Camera.activeWindows() > 0);

        RunMetrics dev12Failed = find(report, ExecutionMode.CLOSED_LOOP_SIMULATION, Policy.DEV12_ACTUAL, "failed_actions");
        assertFalse(dev12Failed.selectedActions().contains("broken_action"));
    }

    @Test
    void openLoopReplayDoesNotAlterObservedFrameTimes() throws Exception {
        Path dev10Dir = FourPolicyReplayLab.resolveDev10ClassesDir();
        ReplayReport report = FourPolicyReplayLab.runAll(dev10Dir);

        RunMetrics openNone = find(report, ExecutionMode.OPEN_LOOP_REPLAY, Policy.NONE, "sustained_deficit");
        RunMetrics openDev10 = find(report, ExecutionMode.OPEN_LOOP_REPLAY, Policy.DEV10_ACTUAL, "sustained_deficit");
        RunMetrics openDev12 = find(report, ExecutionMode.OPEN_LOOP_REPLAY, Policy.DEV12_ACTUAL, "sustained_deficit");

        assertEquals(openNone.meanMs(), openDev10.meanMs(), 1e-6);
        assertEquals(openNone.meanMs(), openDev12.meanMs(), 1e-6);
    }

    @Test
    void jsonExportContainsMetadataAndBothModes() throws Exception {
        Path dev10Dir = FourPolicyReplayLab.resolveDev10ClassesDir();
        ReplayReport report = FourPolicyReplayLab.runAll(dev10Dir);
        String json = FourPolicyReplayLab.toJson(report);

        assertTrue(json.contains("\"dev10Commit\": \"a618453\""));
        assertTrue(json.contains("\"closedLoopResults\""));
        assertTrue(json.contains("\"openLoopResults\""));
        assertTrue(json.contains("\"DEV10_ACTUAL\""));
        assertTrue(json.contains("\"DEV12_ACTUAL\""));
    }

    private static RunMetrics find(ReplayReport report, ExecutionMode mode, Policy policy, String scenario) {
        var list = mode == ExecutionMode.CLOSED_LOOP_SIMULATION ? report.closedLoopResults() : report.openLoopResults();
        return list.stream()
                .filter(m -> m.policy() == policy && m.scenario().equals(scenario))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing result for " + mode + " " + policy + " " + scenario));
    }
}
