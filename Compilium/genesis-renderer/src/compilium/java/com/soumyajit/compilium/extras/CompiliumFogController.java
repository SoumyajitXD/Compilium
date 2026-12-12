package com.soumyajit.compilium.extras;

import com.soumyajit.compilium.config.CompiliumConfigSnapshot;

/**
 * Pure-Java fog policy for Compilium terrain fog toggles and True Darkness fog scaling.
 */
public final class CompiliumFogController {
    private CompiliumFogController() { }

    public static boolean isTerrainFogEnabled(String dimensionId, boolean shadersActive, CompiliumConfigSnapshot snap) {
        if (shadersActive || snap == null) {
            return true;
        }
        if (!snap.fogEnabled()) {
            return false;
        }
        if ("minecraft:overworld".equals(dimensionId)) {
            return snap.overworldFogEnabled();
        }
        if ("minecraft:the_nether".equals(dimensionId)) {
            return snap.netherFogEnabled();
        }
        if ("minecraft:the_end".equals(dimensionId)) {
            return snap.endFogEnabled();
        }
        return true;
    }

    public static float computeFogColorScale(String dimensionId, boolean shadersActive, CompiliumConfigSnapshot snap) {
        if (shadersActive || snap == null) {
            return 1.0f;
        }
        if ("minecraft:the_nether".equals(dimensionId)) {
            return TrueDarknessEngine.computeNetherFogScale(snap);
        }
        if ("minecraft:the_end".equals(dimensionId)) {
            return TrueDarknessEngine.computeEndFogScale(snap);
        }
        return 1.0f;
    }
}
