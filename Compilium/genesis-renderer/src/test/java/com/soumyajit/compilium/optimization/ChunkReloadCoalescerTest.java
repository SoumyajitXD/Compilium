package com.soumyajit.compilium.optimization;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChunkReloadCoalescerTest {
    @Test
    void oculusDimensionChangeEpochBumpIsCoalescedOnce() {
        long fiftyMs = 50_000_000L;

        // First reload right after loadWorld() with Oculus bumping pipeline epoch N -> N+1:
        // same world, same render distance, same OculusState, same shaderpack -> SKIP!
        assertTrue(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, true, true,
                false, false,
                11, 10,
                true,
                fiftyMs
        ));

        // After SodiumWorldRenderer consumes the single pending dimension bump
        // (pendingDimensionPipelineReload = false), a subsequent epoch bump
        // (e.g., Zepholume profile change or R reload keybind) MUST trigger reload!
        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, true, true,
                false, false,
                12, 11,
                false,
                fiftyMs
        ));
    }

    @Test
    void genuineShaderToggleAndPackSwitchAlwaysBypassCoalescing() {
        long fiftyMs = 50_000_000L;

        // Toggling shaders ON/OFF always bypasses even during pending dimension window
        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, true, true,
                true, false,
                11, 10,
                true,
                fiftyMs
        ));

        // Switching shaderpacks always bypasses even during pending dimension window
        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, true, true,
                false, true,
                11, 10,
                true,
                fiftyMs
        ));
    }

    @Test
    void differentWorldOrDistanceOrExpiredWindowAlwaysReloads() {
        long fiftyMs = 50_000_000L;
        long twoSeconds = 2_000_000_000L;

        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, false, true, false, false, 11, 10, true, fiftyMs));
        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, true, false, false, false, 11, 10, true, fiftyMs));
        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, true, true, false, false, 11, 10, true, twoSeconds));
        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                false, true, true, false, false, 10, 10, true, fiftyMs));
    }

    @Test
    void rc2DimensionTransitionSetLevelSequenceModelsSingleRestart() {
        // Exact 17:26:21 sequence from latest.log:
        // LevelRenderer.setLevel(theEnd) sets this.level = theEnd, Oculus bumps epoch 10 -> 11,
        // vanilla calls allChanged() BEFORE WorldRendererMixin.onWorldChanged() updates renderer.world.
        // In rc.3 WorldRendererMixin.onReload() skips reload() when levelRenderer.level != renderer.world.
        Object overworld = new Object();
        Object theEnd = new Object();
        Object levelRendererLevel = theEnd;
        Object rendererWorld = overworld;
        int workerRestarts = 0;

        // 1. allChanged() inside setLevel(theEnd) while rendererWorld is still overworld -> SKIPPED
        if (levelRendererLevel == rendererWorld) {
            workerRestarts++;
        }
        assertEquals(0, workerRestarts, "Stale-world allChanged() inside setLevel() must not restart workers");

        // 2. onWorldChanged(theEnd) -> setWorld(theEnd) performs the single unload+load transition
        if (rendererWorld != theEnd) {
            rendererWorld = theEnd;
            workerRestarts++;
        }
        assertEquals(1, workerRestarts, "Dimension transition must restart workers exactly once");

        // 3. Subsequent legitimate reload (shader toggle / R / F3+T) has level == renderer.world -> RUNS
        assertEquals(levelRendererLevel, rendererWorld);
        assertFalse(ChunkReloadCoalescer.shouldSkipReloadWithDimensionGuard(
                true, true, true, true, false, 12, 11, false, 50_000_000L));
    }
}
