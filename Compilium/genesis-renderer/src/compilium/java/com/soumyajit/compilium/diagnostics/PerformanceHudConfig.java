package com.soumyajit.compilium.diagnostics;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure-Java configuration types, color helpers, and screen positioning math
 * for the Compilium Performance HUD.
 */
public final class PerformanceHudConfig {
    public static final Pattern HEX_COLOR_PATTERN = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    public enum Mode {
        MINIMAL("Minimal"),
        DETAILED("Detailed"),
        ADVANCED("Advanced");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public Mode next() {
            Mode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public static Mode parse(String raw) {
            if (raw == null) return DETAILED;
            for (Mode m : values()) {
                if (m.name().equalsIgnoreCase(raw.trim())) {
                    return m;
                }
            }
            return DETAILED;
        }

        public static boolean isValid(String raw) {
            if (raw == null) return false;
            for (Mode m : values()) {
                if (m.name().equalsIgnoreCase(raw.trim())) {
                    return true;
                }
            }
            return false;
        }
    }

    public enum Position {
        TOP_LEFT("Top-Left"),
        TOP_RIGHT("Top-Right"),
        BOTTOM_LEFT("Bottom-Left"),
        BOTTOM_RIGHT("Bottom-Right");

        private final String label;

        Position(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public Position next() {
            Position[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public static Position parse(String raw) {
            if (raw == null) return TOP_LEFT;
            for (Position p : values()) {
                if (p.name().equalsIgnoreCase(raw.trim())) {
                    return p;
                }
            }
            return TOP_LEFT;
        }

        public static boolean isValid(String raw) {
            if (raw == null) return false;
            for (Position p : values()) {
                if (p.name().equalsIgnoreCase(raw.trim())) {
                    return true;
                }
            }
            return false;
        }
    }

    public record Anchor(int x, int y) { }

    private PerformanceHudConfig() { }

    public static boolean isValidHexColor(String raw) {
        return raw != null && HEX_COLOR_PATTERN.matcher(raw.trim()).matches();
    }

    public static int parseRgb(String raw, int fallbackRgb) {
        if (!isValidHexColor(raw)) {
            return fallbackRgb & 0x00FFFFFF;
        }
        return Integer.parseInt(raw.trim().substring(1), 16) & 0x00FFFFFF;
    }

    public static int withAlpha(int rgb, double opacity) {
        double clamped = Double.isFinite(opacity) ? Math.max(0.0D, Math.min(1.0D, opacity)) : 0.45D;
        int alpha = (int) Math.round(clamped * 255.0D) & 0xFF;
        return (alpha << 24) | (rgb & 0x00FFFFFF);
    }

    public static int dynamicFpsRgb(double fps, int targetFps, int fallbackRgb) {
        if (!Double.isFinite(fps) || fps <= 0.0D) {
            return fallbackRgb & 0x00FFFFFF;
        }
        int effectiveTarget = Math.max(20, targetFps);
        double greenThreshold = Math.min(60.0D, effectiveTarget * 0.90D);
        double yellowThreshold = Math.max(25.0D, effectiveTarget * 0.50D);
        if (fps >= greenThreshold) {
            return 0x55FF77;
        }
        if (fps >= yellowThreshold) {
            return 0xFFDD55;
        }
        return 0xFF5555;
    }

    /**
     * Computes the top-left anchor in GUI-scaled screen coordinates for a HUD box
     * of unscaled size {@code (boxWidth, boxHeight)} rendered at {@code scale}.
     */
    public static Anchor computeAnchor(
            Position position,
            int screenWidth,
            int screenHeight,
            int boxWidth,
            int boxHeight,
            double scale,
            int offsetX,
            int offsetY
    ) {
        double safeScale = Double.isFinite(scale) ? Math.max(0.25D, Math.min(4.0D, scale)) : 1.0D;
        int scaledW = Math.max(1, (int) Math.ceil(boxWidth * safeScale));
        int scaledH = Math.max(1, (int) Math.ceil(boxHeight * safeScale));
        int maxX = Math.max(0, screenWidth - scaledW);
        int maxY = Math.max(0, screenHeight - scaledH);
        int x = switch (position) {
            case TOP_LEFT, BOTTOM_LEFT -> offsetX;
            case TOP_RIGHT, BOTTOM_RIGHT -> screenWidth - scaledW - offsetX;
        };
        int y = switch (position) {
            case TOP_LEFT, TOP_RIGHT -> offsetY;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> screenHeight - scaledH - offsetY;
        };
        return new Anchor(Math.max(0, Math.min(maxX, x)), Math.max(0, Math.min(maxY, y)));
    }

    public static String nextPresetHexColor(String current) {
        String[] presets = {"#FFFFFF", "#55FF77", "#55DDFF", "#FFDD55", "#FF8844", "#E0E0E0"};
        String norm = current == null ? "" : current.trim().toUpperCase(Locale.ROOT);
        for (int i = 0; i < presets.length; i++) {
            if (presets[i].equals(norm)) {
                return presets[(i + 1) % presets.length];
            }
        }
        return presets[0];
    }
}
