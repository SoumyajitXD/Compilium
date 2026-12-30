package com.soumyajit.compilium.extras;

import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import java.util.Locale;

/**
 * Pure-Java fog policy for Compilium terrain fog toggles, True Darkness fog scaling,
 * and one-shot per-dimension runtime fog diagnostics.
 */
public final class CompiliumFogController {
    private static String lastDiagDimensionId;
    private static boolean lastDiagShadersActive;
    private static int diagFramesObservedInDimension;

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

    /**
     * One-shot latch: returns {@code true} strictly once per dimension entry (or shader toggle
     * within that dimension) after at least one terrain frame has had a chance to render.
     */
    public static synchronized boolean shouldEmitDimensionDiag(String dimensionId, boolean shadersActive, int renderedSections) {
        if (dimensionId == null || dimensionId.isEmpty()) {
            return false;
        }
        boolean dimOrShaderChanged = !dimensionId.equals(lastDiagDimensionId) || shadersActive != lastDiagShadersActive;
        if (dimOrShaderChanged) {
            if (renderedSections <= 0 && diagFramesObservedInDimension < 2) {
                diagFramesObservedInDimension++;
                return false;
            }
            lastDiagDimensionId = dimensionId;
            lastDiagShadersActive = shadersActive;
            diagFramesObservedInDimension = 0;
            return true;
        }
        return false;
    }

    public static synchronized void resetDimensionDiag() {
        lastDiagDimensionId = null;
        lastDiagShadersActive = false;
        diagFramesObservedInDimension = 0;
    }

    public static String formatDimensionDiag(
            String dimensionId,
            boolean shadersActive,
            boolean bossFog,
            float fogStart,
            float fogEnd,
            String fogShape,
            float r,
            float g,
            float b,
            float a,
            boolean endFogEnabled,
            String darknessMode,
            boolean darknessActive,
            boolean fogOcclusion,
            int renderedSections,
            int totalSections
    ) {
        return String.format(
                Locale.ROOT,
                "[Compilium Diag] dim=%s shaders=%s bossFog=%s fogStart=%.2f fogEnd=%.2f fogShape=%s fogRGBA=%.3f,%.3f,%.3f,%.3f endFog=%s darkness=%s/%s fogOcclusion=%s sections=%d/%d",
                dimensionId,
                shadersActive,
                bossFog,
                fogStart,
                fogEnd,
                fogShape,
                r, g, b, a,
                endFogEnabled,
                darknessMode,
                darknessActive,
                fogOcclusion,
                renderedSections,
                totalSections
        );
    }
}
