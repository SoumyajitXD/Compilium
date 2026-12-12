package com.soumyajit.compilium.extras;

import java.util.Locale;

/**
 * Pure-Java enums and helpers for Compilium display mode and HUD metric options.
 */
public final class DisplayOptions {
    public enum FullscreenMode {
        WINDOWED("Windowed"),
        BORDERLESS("Borderless"),
        FULLSCREEN("Fullscreen");

        private final String label;

        FullscreenMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static FullscreenMode parse(String raw) {
            if (raw == null) return WINDOWED;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (FullscreenMode m : values()) {
                if (m.name().equals(norm)) return m;
            }
            return WINDOWED;
        }

        public static boolean isValid(String raw) {
            if (raw == null) return false;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (FullscreenMode m : values()) {
                if (m.name().equals(norm)) return true;
            }
            return false;
        }
    }

    public enum BorderlessAttachMode {
        OFF("Off"),
        ATTACH("Attach"),
        REPLACE("Replace");

        private final String label;

        BorderlessAttachMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static BorderlessAttachMode parse(String raw) {
            if (raw == null) return OFF;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (BorderlessAttachMode m : values()) {
                if (m.name().equals(norm)) return m;
            }
            return OFF;
        }

        public static boolean isValid(String raw) {
            if (raw == null) return false;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (BorderlessAttachMode m : values()) {
                if (m.name().equals(norm)) return true;
            }
            return false;
        }
    }

    public enum HudDisplayMetrics {
        OFF("Off"),
        ON("All"),
        GPU("GPU"),
        RAM("RAM");

        private final String label;

        HudDisplayMetrics(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static HudDisplayMetrics parse(String raw) {
            if (raw == null) return OFF;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (HudDisplayMetrics m : values()) {
                if (m.name().equals(norm)) return m;
            }
            return OFF;
        }

        public static boolean isValid(String raw) {
            if (raw == null) return false;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (HudDisplayMetrics m : values()) {
                if (m.name().equals(norm)) return true;
            }
            return false;
        }
    }

    public enum HudTextGravity {
        LEFT("Left"),
        CENTER("Center"),
        RIGHT("Right");

        private final String label;

        HudTextGravity(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static HudTextGravity parse(String raw) {
            if (raw == null) return LEFT;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (HudTextGravity g : values()) {
                if (g.name().equals(norm)) return g;
            }
            return LEFT;
        }

        public static boolean isValid(String raw) {
            if (raw == null) return false;
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (HudTextGravity g : values()) {
                if (g.name().equals(norm)) return true;
            }
            return false;
        }
    }

    private DisplayOptions() { }
}
