package com.soumyajit.compilium.extras;

import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java and runtime lighting math for Compilium True Darkness.
 * <p>
 * Adjusts lightmap luminance floors cleanly without a screen-space overlay,
 * preserving block lights (torches, lava, modded emitters), night vision,
 * sky flashes, and shader-controlled lighting (Oculus / Zepholume).
 */
public final class TrueDarknessEngine {
    public enum Mode {
        OFF(-1.0f, "Off"),
        DIM(0.12f, "Dim"),
        DARK(0.08f, "Dark"),
        TOTAL_DARKNESS(0.04f, "Total Darkness"),
        PITCH_BLACK(0.0f, "Pitch Black");

        private final float floor;
        private final String label;

        Mode(float floor, String label) {
            this.floor = floor;
            this.label = label;
        }

        public float floor() {
            return floor;
        }

        public String label() {
            return label;
        }

        public static Mode parse(String raw) {
            if (raw == null) return OFF;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (Mode m : values()) {
                if (m.name().equals(norm)) return m;
            }
            return OFF;
        }

        public static boolean isValid(String raw) {
            if (raw == null) return false;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (Mode m : values()) {
                if (m.name().equals(norm)) return true;
            }
            return false;
        }
    }

    private TrueDarknessEngine() { }

    public static boolean isDarknessActive(
            Mode mode,
            String dimensionId,
            boolean hasSkyLight,
            boolean shadersActive,
            CompiliumConfigSnapshot snap
    ) {
        if (mode == null || mode == Mode.OFF || shadersActive || snap == null) {
            return false;
        }
        return isDimensionEnabled(dimensionId, hasSkyLight, snap);
    }

    public static boolean isDimensionEnabled(String dimensionId, boolean hasSkyLight, CompiliumConfigSnapshot snap) {
        if (dimensionId == null || snap == null) {
            return false;
        }
        if ("minecraft:overworld".equals(dimensionId)) {
            return snap.darknessEnableOnOverworld();
        }
        if ("minecraft:the_nether".equals(dimensionId)) {
            return snap.darknessEnableOnNether();
        }
        if ("minecraft:the_end".equals(dimensionId)) {
            return snap.darknessEnableOnEnd();
        }
        if (!hasSkyLight && snap.darknessEnableOnSkyless()) {
            return true;
        }
        List<String> whitelist = snap.darknessDimensionWhitelist();
        if (whitelist != null && !whitelist.isEmpty()) {
            for (String entry : whitelist) {
                if (matchesDimension(entry, dimensionId)) {
                    return true;
                }
            }
        }
        return snap.darknessEnableInOtherDimensions();
    }

    private static boolean matchesDimension(String pattern, String dimensionId) {
        if (pattern == null || pattern.isEmpty()) return false;
        if (pattern.endsWith(":*")) {
            String ns = pattern.substring(0, pattern.length() - 1);
            return dimensionId.startsWith(ns);
        }
        return pattern.equals(dimensionId);
    }

    /**
     * Computes moon brightness contribution in [0.0, 1.0].
     * Vanilla {@code getMoonBrightness()} is 0.0 at new moon and 1.0 at full moon.
     */
    public static float computeMoonFactor(
            float vanillaMoonBrightness,
            boolean useMoonPhases,
            int newMoonPct,
            int fullMoonPct
    ) {
        float minB = clamp01(newMoonPct / 100.0f);
        float maxB = clamp01(fullMoonPct / 100.0f);
        if (!useMoonPhases) {
            return minB;
        }
        float t = clamp01(vanillaMoonBrightness);
        return minB + (maxB - minB) * t;
    }

    /**
     * Computes effective minimum ambient floor in [0.0, 1.0].
     * For skylit dimensions, moon phase modulates the floor upward up to {@code max(mode.floor(), moonFactor)}.
     */
    public static float computeEffectiveFloor(Mode mode, float moonFactor, boolean hasSkyLight, boolean isOverworld) {
        if (mode == null || mode == Mode.OFF) {
            return 1.0f;
        }
        float base = clamp01(mode.floor());
        if (hasSkyLight && isOverworld) {
            // At pitch black (0.0) with full moon (0.25), allow moonlight to lift the floor to 0.25 * 0.25..moonFactor
            // Specifically: base + (1.0 - base) * moonFactor * 0.25f? No, direct lerp/max:
            // When newMoon=0%, fullMoon=25%, PITCH_BLACK(0.0) -> 0.0 at new moon, 0.25 at full moon.
            return Math.max(base, clamp01(moonFactor));
        }
        return base;
    }

    public static float computeNetherFogScale(CompiliumConfigSnapshot snap) {
        if (snap == null || Mode.parse(snap.darknessMode()) == Mode.OFF || !snap.darknessEnableOnNether()) {
            return 1.0f;
        }
        return clamp01(snap.darknessNetherFogBrightness() / 100.0f);
    }

    public static float computeEndFogScale(CompiliumConfigSnapshot snap) {
        if (snap == null || Mode.parse(snap.darknessMode()) == Mode.OFF || !snap.darknessEnableOnEnd()) {
            return 1.0f;
        }
        return clamp01(snap.darknessEndFogBrightness() / 100.0f);
    }

    /**
     * Applies True Darkness transformation to a single ABGR lightmap pixel (NativeImage format: 0xAABBGGRR).
     *
     * @param abgr             original lightmap pixel in ABGR format
     * @param blockLight       block light level [0..15]
     * @param skyLight         sky light level [0..15]
     * @param effectiveFloor   minimum sky/ambient luminance floor [0..1]
     * @param skyDarkenFactor  current sky brightness factor in [0..1] (1.0 = noon, 0.0 = midnight/cave)
     * @param blockLightOnly   if true, only darkens when blockLight == 0 (or preserves block light strongly)
     * @param nightVisionScale night vision strength [0..1]; 1.0 disables darkness
     * @param skyFlashScale    lightning flash strength [0..1]
     * @return transformed ABGR pixel
     */
    public static int transformLightmapPixel(
            int abgr,
            int blockLight,
            int skyLight,
            float effectiveFloor,
            float skyDarkenFactor,
            boolean blockLightOnly,
            float nightVisionScale,
            float skyFlashScale
    ) {
        if (effectiveFloor >= 0.999f || nightVisionScale >= 0.999f) {
            return abgr;
        }
        float nvKeep = clamp01(nightVisionScale);
        float flashKeep = clamp01(skyFlashScale);
        float bypass = Math.max(nvKeep, flashKeep);

        // Vanilla block light contribution curve: ~ (b / 15)^1.5
        float blockFactor = clamp01(blockLight / 15.0f);
        float blockContrib = blockFactor * (float) Math.sqrt(blockFactor);

        if (blockLightOnly && blockLight > 0) {
            // Preserve block-lit texels completely when blockLightOnly is active
            return abgr;
        }

        // Sky contribution at this texel: scaled by skyLight/15 and time-of-day skyDarkenFactor
        float skyFactor = clamp01(skyLight / 15.0f);
        float skyContrib = skyFactor * clamp01(skyDarkenFactor);

        // Target luminance multiplier in [effectiveFloor, 1.0] driven by actual light (sky + block)
        float combinedLight = Math.max(blockContrib, skyContrib);
        float targetScale = effectiveFloor + (1.0f - effectiveFloor) * combinedLight;
        // Blend back toward 1.0 if night vision or lightning flash is active
        float finalScale = targetScale + (1.0f - targetScale) * bypass;

        int a = (abgr >>> 24) & 0xFF;
        int b = (abgr >>> 16) & 0xFF;
        int g = (abgr >>> 8) & 0xFF;
        int r = abgr & 0xFF;

        int nr = clampByte(Math.round(r * finalScale));
        int ng = clampByte(Math.round(g * finalScale));
        int nb = clampByte(Math.round(b * finalScale));
        return (a << 24) | (nb << 16) | (ng << 8) | nr;
    }

    private static float clamp01(float v) {
        if (v <= 0.0f) return 0.0f;
        if (v >= 1.0f) return 1.0f;
        return v;
    }

    private static int clampByte(int v) {
        if (v <= 0) return 0;
        if (v >= 255) return 255;
        return v;
    }
}
