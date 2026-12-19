package com.soumyajit.compilium.config;

import com.soumyajit.compilium.compatibility.ModCompatibility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ConfigUxAndEffectiveReportTest {
    @Test
    void customTargetFpsPreservesBehavioralProfilePolicy(@TempDir Path dir) throws Exception {
        CompiliumConfigService svc = CompiliumConfigService.openDirectory(dir);
        var edit = svc.beginEdit();
        edit.set("general.profile", PerformanceProfile.CONSERVATIVE.name());
        edit.set("adaptive.targetFps", 75);
        var res = edit.apply();

        assertEquals("CONSERVATIVE", res.committed().performanceProfile());
        assertEquals(75, res.committed().targetFps());
        assertFalse(PerformanceProfile.valueOf(res.committed().performanceProfile()).allowsAdaptiveQualityReductions());
    }

    @Test
    void recommendedOptimizationsRespectCompatibilityAndSupportCancel(@TempDir Path dir) throws Exception {
        CompiliumConfigService svc = CompiliumConfigService.openDirectory(dir);
        // Disable all 8 core optimizations first
        var disableEdit = svc.beginEdit();
        for (String key : CompiliumConfigService.RECOMMENDED_OPTIMIZATION_KEYS) {
            disableEdit.set(key, false);
        }
        disableEdit.set("rendering.entityScale", 0.75);
        disableEdit.apply();

        // Simulate EntityCulling mod present -> entityCullingNoAlloc is compatibility-restricted
        ModCompatibility.EnvironmentSnapshot envWithEntityCulling = new ModCompatibility.EnvironmentSnapshot(
                true, false, false, false, false,
                ModCompatibility.OculusState.ABSENT,
                false, false, true, false,
                List.of(), List.of(), false, ModCompatibility.OculusState.ABSENT
        );

        // Stage recommended optimizations and then Cancel -> nothing persisted
        var cancelEdit = svc.beginEdit();
        var staged = CompiliumConfigService.stageRecommendedOptimizations(cancelEdit, envWithEntityCulling);
        assertEquals(7, staged.enabledKeys().size());
        assertEquals(List.of("optimization.entityCullingNoAlloc"), staged.compatibilityRestrictedKeys());
        cancelEdit.cancel();
        assertFalse(svc.effective().skipEmptyParticleBuckets());
        assertEquals(0.75, svc.effective().entityRenderScale(), 1e-9);

        // Now apply via EditSession -> 7 enabled, visual quality setting untouched
        var applyEdit = svc.beginEdit();
        CompiliumConfigService.stageRecommendedOptimizations(applyEdit, envWithEntityCulling);
        applyEdit.apply();
        assertTrue(svc.effective().skipEmptyParticleBuckets());
        assertFalse(svc.effective().entityCullingNoAlloc());
        assertEquals(0.75, svc.effective().entityRenderScale(), 1e-9);
    }

    @Test
    void effectiveConfigReportDistinguishesConfiguredRestrictedAndActive(@TempDir Path dir) throws Exception {
        CompiliumConfigService svc = CompiliumConfigService.openDirectory(dir);
        ModCompatibility.EnvironmentSnapshot envWithEntityCulling = new ModCompatibility.EnvironmentSnapshot(
                true, false, false, false, false,
                ModCompatibility.OculusState.ABSENT,
                false, false, true, false,
                List.of(), List.of(), false, ModCompatibility.OculusState.ABSENT
        );
        List<EffectiveConfigReport.Entry> report = EffectiveConfigReport.evaluateCoreOptimizations(
                svc.committed(), svc.effective(), Set.of(), envWithEntityCulling, Set.of());
        assertEquals(8, report.size());
        var ecEntry = report.stream()
                .filter(e -> e.key().equals("optimization.entityCullingNoAlloc"))
                .findFirst()
                .orElseThrow();
        assertTrue(ecEntry.configured());
        assertTrue(ecEntry.enabled());
        assertTrue(ecEntry.compatibilityRestricted());
        assertFalse(ecEntry.actuallyActive());
    }
}
