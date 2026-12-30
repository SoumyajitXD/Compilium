package com.soumyajit.compilium.config;

import net.minecraftforge.common.ForgeConfigSpec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent, side-safe server configuration specification and validated snapshot model.
 * <p>
 * Registered as {@code ModConfig.Type.COMMON} with filename {@value #FILE_NAME} so it stays
 * strictly local to the installation (no custom server-to-client sync packet required),
 * completely separate from client rendering settings ({@code compilium-client.toml} /
 * {@code compilium-settings.dat}).
 * <p>
 * Zero Minecraft client, OpenGL, LWJGL, GUI, HUD, or shader references.
 */
public final class ServerConfig {
    public static final String FILE_NAME = "compilium-server.toml";

    public static final boolean DEFAULT_DIAGNOSTICS_ENABLED = true;
    public static final boolean DEFAULT_ADAPTIVE_LEARNING_ENABLED = true;
    public static final double DEFAULT_TARGET_MSPT = 40.0;
    public static final double MIN_TARGET_MSPT = 10.0;
    public static final double MAX_TARGET_MSPT = 50.0;

    public static final int DEFAULT_SUSTAINED_OVERLOAD_TICKS = 60;
    public static final int MIN_SUSTAINED_OVERLOAD_TICKS = 10;
    public static final int MAX_SUSTAINED_OVERLOAD_TICKS = 1200;

    public static final int DEFAULT_LOG_COOLDOWN_SECONDS = 60;
    public static final int MIN_LOG_COOLDOWN_SECONDS = 5;
    public static final int MAX_LOG_COOLDOWN_SECONDS = 3600;

    public static final double DEFAULT_MEMORY_PRESSURE_RATIO = 0.85;
    public static final double MIN_MEMORY_PRESSURE_RATIO = 0.50;
    public static final double MAX_MEMORY_PRESSURE_RATIO = 0.98;

    public static final int DEFAULT_RECOVERY_TICKS = 40;
    public static final int MIN_RECOVERY_TICKS = 10;
    public static final int MAX_RECOVERY_TICKS = 600;

    public static final int DEFAULT_WARMUP_TICKS = 20;
    public static final int MIN_WARMUP_TICKS = 1;
    public static final int MAX_WARMUP_TICKS = 400;

    public static final String KEY_DIAGNOSTICS_ENABLED = "server.diagnosticsEnabled";
    public static final String KEY_ADAPTIVE_LEARNING_ENABLED = "server.adaptiveLearningEnabled";
    public static final String KEY_TARGET_MSPT = "server.targetMspt";
    public static final String KEY_SUSTAINED_OVERLOAD_TICKS = "server.sustainedOverloadTicks";
    public static final String KEY_LOG_COOLDOWN_SECONDS = "server.logCooldownSeconds";
    public static final String KEY_MEMORY_PRESSURE_RATIO = "server.memoryPressureRatio";
    public static final String KEY_RECOVERY_TICKS = "server.recoveryTicks";
    public static final String KEY_WARMUP_TICKS = "server.warmupTicks";

    public record SettingMetadata(
            String key,
            CompiliumConfigSchema.ValueType type,
            Object defaultValue,
            double minValue,
            double maxValue,
            boolean restartRequired,
            String description
    ) { }

    public record Snapshot(
            boolean serverDiagnosticsEnabled,
            boolean serverAdaptiveLearningEnabled,
            double serverTargetMspt,
            int serverSustainedOverloadTicks,
            int serverLogCooldownSeconds,
            double serverMemoryPressureRatio,
            int serverRecoveryTicks,
            int serverWarmupTicks
    ) {
        private static final Snapshot DEFAULTS = new Snapshot(
                DEFAULT_DIAGNOSTICS_ENABLED,
                DEFAULT_ADAPTIVE_LEARNING_ENABLED,
                DEFAULT_TARGET_MSPT,
                DEFAULT_SUSTAINED_OVERLOAD_TICKS,
                DEFAULT_LOG_COOLDOWN_SECONDS,
                DEFAULT_MEMORY_PRESSURE_RATIO,
                DEFAULT_RECOVERY_TICKS,
                DEFAULT_WARMUP_TICKS
        );

        public static Snapshot defaults() {
            return DEFAULTS;
        }

        public static Snapshot validateAndClamp(
                boolean diagnosticsEnabled,
                boolean adaptiveLearningEnabled,
                double targetMspt,
                int sustainedOverloadTicks,
                int logCooldownSeconds,
                double memoryPressureRatio,
                int recoveryTicks,
                int warmupTicks
        ) {
            return new Snapshot(
                    diagnosticsEnabled,
                    adaptiveLearningEnabled,
                    clampDouble(targetMspt, MIN_TARGET_MSPT, MAX_TARGET_MSPT, DEFAULT_TARGET_MSPT),
                    clampInt(sustainedOverloadTicks, MIN_SUSTAINED_OVERLOAD_TICKS, MAX_SUSTAINED_OVERLOAD_TICKS),
                    clampInt(logCooldownSeconds, MIN_LOG_COOLDOWN_SECONDS, MAX_LOG_COOLDOWN_SECONDS),
                    clampDouble(memoryPressureRatio, MIN_MEMORY_PRESSURE_RATIO, MAX_MEMORY_PRESSURE_RATIO, DEFAULT_MEMORY_PRESSURE_RATIO),
                    clampInt(recoveryTicks, MIN_RECOVERY_TICKS, MAX_RECOVERY_TICKS),
                    clampInt(warmupTicks, MIN_WARMUP_TICKS, MAX_WARMUP_TICKS)
            );
        }
    }

    public record ParseResult(Snapshot snapshot, List<String> warnings) {
        public ParseResult {
            Objects.requireNonNull(snapshot, "snapshot");
            warnings = List.copyOf(warnings);
        }

        public boolean hadWarnings() {
            return !warnings.isEmpty();
        }
    }

    private static final Map<String, SettingMetadata> METADATA;
    private static final Set<String> RESTART_REQUIRED_KEYS = Set.of(KEY_WARMUP_TICKS);

    static {
        Map<String, SettingMetadata> map = new LinkedHashMap<>();
        map.put(KEY_DIAGNOSTICS_ENABLED, new SettingMetadata(
                KEY_DIAGNOSTICS_ENABLED, CompiliumConfigSchema.ValueType.BOOLEAN, DEFAULT_DIAGNOSTICS_ENABLED,
                0, 0, false,
                "Enable lightweight server tick diagnostics (read-only; never alters gameplay rules)."));
        map.put(KEY_ADAPTIVE_LEARNING_ENABLED, new SettingMetadata(
                KEY_ADAPTIVE_LEARNING_ENABLED, CompiliumConfigSchema.ValueType.BOOLEAN, DEFAULT_ADAPTIVE_LEARNING_ENABLED,
                0, 0, false,
                "Enable optional server-side CAML advisory prediction when attached."));
        map.put(KEY_TARGET_MSPT, new SettingMetadata(
                KEY_TARGET_MSPT, CompiliumConfigSchema.ValueType.DOUBLE, DEFAULT_TARGET_MSPT,
                MIN_TARGET_MSPT, MAX_TARGET_MSPT, false,
                "Target mean tick duration in milliseconds before pressure warnings begin."));
        map.put(KEY_SUSTAINED_OVERLOAD_TICKS, new SettingMetadata(
                KEY_SUSTAINED_OVERLOAD_TICKS, CompiliumConfigSchema.ValueType.INT, DEFAULT_SUSTAINED_OVERLOAD_TICKS,
                MIN_SUSTAINED_OVERLOAD_TICKS, MAX_SUSTAINED_OVERLOAD_TICKS, false,
                "Consecutive ticks at/above target MSPT required to classify sustained overload."));
        map.put(KEY_LOG_COOLDOWN_SECONDS, new SettingMetadata(
                KEY_LOG_COOLDOWN_SECONDS, CompiliumConfigSchema.ValueType.INT, DEFAULT_LOG_COOLDOWN_SECONDS,
                MIN_LOG_COOLDOWN_SECONDS, MAX_LOG_COOLDOWN_SECONDS, false,
                "Minimum interval in seconds between rate-limited server diagnostic log lines."));
        map.put(KEY_MEMORY_PRESSURE_RATIO, new SettingMetadata(
                KEY_MEMORY_PRESSURE_RATIO, CompiliumConfigSchema.ValueType.DOUBLE, DEFAULT_MEMORY_PRESSURE_RATIO,
                MIN_MEMORY_PRESSURE_RATIO, MAX_MEMORY_PRESSURE_RATIO, false,
                "JVM heap usage ratio threshold for MEMORY_PRESSURE classification."));
        map.put(KEY_RECOVERY_TICKS, new SettingMetadata(
                KEY_RECOVERY_TICKS, CompiliumConfigSchema.ValueType.INT, DEFAULT_RECOVERY_TICKS,
                MIN_RECOVERY_TICKS, MAX_RECOVERY_TICKS, false,
                "Consecutive healthy ticks required to recover from an overloaded state (hysteresis)."));
        map.put(KEY_WARMUP_TICKS, new SettingMetadata(
                KEY_WARMUP_TICKS, CompiliumConfigSchema.ValueType.INT, DEFAULT_WARMUP_TICKS,
                MIN_WARMUP_TICKS, MAX_WARMUP_TICKS, true,
                "Initial tick baseline length before overload classification activates (restart required)."));
        METADATA = Collections.unmodifiableMap(map);
    }

    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.BooleanValue SERVER_DIAGNOSTICS_ENABLED = BUILDER
            .comment("Enable lightweight server tick diagnostics (read-only; never alters gameplay rules, mob spawning, or entity AI).")
            .define(KEY_DIAGNOSTICS_ENABLED, DEFAULT_DIAGNOSTICS_ENABLED);

    public static final ForgeConfigSpec.BooleanValue SERVER_ADAPTIVE_LEARNING_ENABLED = BUILDER
            .comment("Enable server-side CAML advisory prediction when attached.")
            .define(KEY_ADAPTIVE_LEARNING_ENABLED, DEFAULT_ADAPTIVE_LEARNING_ENABLED);

    public static final ForgeConfigSpec.DoubleValue SERVER_TARGET_MSPT = BUILDER
            .comment("Target server tick duration in milliseconds before sustained-pressure diagnostics activate.")
            .defineInRange(KEY_TARGET_MSPT, DEFAULT_TARGET_MSPT, MIN_TARGET_MSPT, MAX_TARGET_MSPT);

    public static final ForgeConfigSpec.IntValue SERVER_SUSTAINED_OVERLOAD_TICKS = BUILDER
            .comment("Consecutive ticks at or above serverTargetMspt required to classify sustained overload.")
            .defineInRange(KEY_SUSTAINED_OVERLOAD_TICKS, DEFAULT_SUSTAINED_OVERLOAD_TICKS,
                    MIN_SUSTAINED_OVERLOAD_TICKS, MAX_SUSTAINED_OVERLOAD_TICKS);

    public static final ForgeConfigSpec.IntValue SERVER_LOG_COOLDOWN_SECONDS = BUILDER
            .comment("Minimum seconds between rate-limited server diagnostic log messages.")
            .defineInRange(KEY_LOG_COOLDOWN_SECONDS, DEFAULT_LOG_COOLDOWN_SECONDS,
                    MIN_LOG_COOLDOWN_SECONDS, MAX_LOG_COOLDOWN_SECONDS);

    public static final ForgeConfigSpec.DoubleValue SERVER_MEMORY_PRESSURE_RATIO = BUILDER
            .comment("Heap usage ratio threshold (0.50-0.98) for MEMORY_PRESSURE classification.")
            .defineInRange(KEY_MEMORY_PRESSURE_RATIO, DEFAULT_MEMORY_PRESSURE_RATIO,
                    MIN_MEMORY_PRESSURE_RATIO, MAX_MEMORY_PRESSURE_RATIO);

    public static final ForgeConfigSpec.IntValue SERVER_RECOVERY_TICKS = BUILDER
            .comment("Consecutive healthy ticks required to clear an overloaded diagnostic state (hysteresis).")
            .defineInRange(KEY_RECOVERY_TICKS, DEFAULT_RECOVERY_TICKS, MIN_RECOVERY_TICKS, MAX_RECOVERY_TICKS);

    public static final ForgeConfigSpec.IntValue SERVER_WARMUP_TICKS = BUILDER
            .comment("Initial ticks collected as baseline before overload warnings activate (restart required).")
            .worldRestart()
            .defineInRange(KEY_WARMUP_TICKS, DEFAULT_WARMUP_TICKS, MIN_WARMUP_TICKS, MAX_WARMUP_TICKS);

    public static final ForgeConfigSpec SPEC = BUILDER.build();

    private ServerConfig() { }

    public static Map<String, SettingMetadata> metadata() {
        return METADATA;
    }

    public static Set<String> restartRequiredKeys() {
        return RESTART_REQUIRED_KEYS;
    }

    public static boolean isRestartRequired(String key) {
        return key != null && RESTART_REQUIRED_KEYS.contains(key);
    }

    /**
     * Reads current values from Forge's loaded config spec with defensive clamping.
     * Falls back cleanly to {@link Snapshot#defaults()} when Forge has not loaded the config yet
     * (e.g., in headless unit tests).
     */
    public static Snapshot snapshotOrDefaults() {
        try {
            if (!SPEC.isLoaded()) {
                return Snapshot.defaults();
            }
            return Snapshot.validateAndClamp(
                    SERVER_DIAGNOSTICS_ENABLED.get(),
                    SERVER_ADAPTIVE_LEARNING_ENABLED.get(),
                    SERVER_TARGET_MSPT.get(),
                    SERVER_SUSTAINED_OVERLOAD_TICKS.get(),
                    SERVER_LOG_COOLDOWN_SECONDS.get(),
                    SERVER_MEMORY_PRESSURE_RATIO.get(),
                    SERVER_RECOVERY_TICKS.get(),
                    SERVER_WARMUP_TICKS.get()
            );
        } catch (RuntimeException ignored) {
            return Snapshot.defaults();
        }
    }

    /**
     * Parses and clamps a string key/value map, recovering safely from malformed, missing,
     * non-finite, or out-of-range values while recording descriptive warnings.
     */
    public static ParseResult parseProperties(Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return new ParseResult(Snapshot.defaults(), List.of());
        }
        List<String> warnings = new ArrayList<>();
        boolean diagnostics = parseBool(raw, KEY_DIAGNOSTICS_ENABLED, DEFAULT_DIAGNOSTICS_ENABLED, warnings);
        boolean adaptive = parseBool(raw, KEY_ADAPTIVE_LEARNING_ENABLED, DEFAULT_ADAPTIVE_LEARNING_ENABLED, warnings);
        double targetMspt = parseDouble(raw, KEY_TARGET_MSPT, DEFAULT_TARGET_MSPT,
                MIN_TARGET_MSPT, MAX_TARGET_MSPT, warnings);
        int overloadTicks = parseInt(raw, KEY_SUSTAINED_OVERLOAD_TICKS, DEFAULT_SUSTAINED_OVERLOAD_TICKS,
                MIN_SUSTAINED_OVERLOAD_TICKS, MAX_SUSTAINED_OVERLOAD_TICKS, warnings);
        int logCooldown = parseInt(raw, KEY_LOG_COOLDOWN_SECONDS, DEFAULT_LOG_COOLDOWN_SECONDS,
                MIN_LOG_COOLDOWN_SECONDS, MAX_LOG_COOLDOWN_SECONDS, warnings);
        double memRatio = parseDouble(raw, KEY_MEMORY_PRESSURE_RATIO, DEFAULT_MEMORY_PRESSURE_RATIO,
                MIN_MEMORY_PRESSURE_RATIO, MAX_MEMORY_PRESSURE_RATIO, warnings);
        int recovery = parseInt(raw, KEY_RECOVERY_TICKS, DEFAULT_RECOVERY_TICKS,
                MIN_RECOVERY_TICKS, MAX_RECOVERY_TICKS, warnings);
        int warmup = parseInt(raw, KEY_WARMUP_TICKS, DEFAULT_WARMUP_TICKS,
                MIN_WARMUP_TICKS, MAX_WARMUP_TICKS, warnings);

        return new ParseResult(
                new Snapshot(diagnostics, adaptive, targetMspt, overloadTicks, logCooldown, memRatio, recovery, warmup),
                warnings
        );
    }

    /**
     * Reads a simple {@code key=value} file with malformed-line and value recovery.
     * Never throws for corrupt syntax; only propagates absent-file as defaults.
     */
    public static ParseResult loadPropertiesFile(Path file) {
        if (file == null || !Files.exists(file)) {
            return new ParseResult(Snapshot.defaults(), List.of());
        }
        List<String> warnings = new ArrayList<>();
        Map<String, String> entries = new LinkedHashMap<>();
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            int lineNo = 0;
            for (String line : lines) {
                lineNo++;
                if (line == null) continue;
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq <= 0 || eq >= trimmed.length() - 1) {
                    warnings.add("Ignored malformed line " + lineNo + ": " + trimmed);
                    continue;
                }
                String key = trimmed.substring(0, eq).trim();
                String value = trimmed.substring(eq + 1).trim();
                entries.put(key, value);
            }
        } catch (IOException | RuntimeException ex) {
            warnings.add("Failed to read " + file.getFileName() + ": " + ex.getMessage() + "; using defaults.");
            return new ParseResult(Snapshot.defaults(), warnings);
        }
        ParseResult parsed = parseProperties(entries);
        warnings.addAll(parsed.warnings());
        return new ParseResult(parsed.snapshot(), warnings);
    }

    private static boolean parseBool(Map<String, String> raw, String key, boolean fallback, List<String> warnings) {
        String val = raw.get(key);
        if (val == null) return fallback;
        String norm = val.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(norm)) return true;
        if ("false".equals(norm)) return false;
        warnings.add("Invalid boolean for " + key + " ('" + val + "'); defaulted to " + fallback);
        return fallback;
    }

    private static int parseInt(Map<String, String> raw, String key, int fallback, int min, int max, List<String> warnings) {
        String val = raw.get(key);
        if (val == null) return fallback;
        try {
            int parsed = Integer.parseInt(val.trim());
            int clamped = clampInt(parsed, min, max);
            if (clamped != parsed) {
                warnings.add("Clamped " + key + " from " + parsed + " to " + clamped + " (range [" + min + ", " + max + "])");
            }
            return clamped;
        } catch (NumberFormatException ex) {
            warnings.add("Invalid integer for " + key + " ('" + val + "'); defaulted to " + fallback);
            return fallback;
        }
    }

    private static double parseDouble(Map<String, String> raw, String key, double fallback, double min, double max, List<String> warnings) {
        String val = raw.get(key);
        if (val == null) return fallback;
        try {
            double parsed = Double.parseDouble(val.trim());
            if (!Double.isFinite(parsed)) {
                warnings.add("Non-finite double for " + key + " ('" + val + "'); defaulted to " + fallback);
                return fallback;
            }
            double clamped = clampDouble(parsed, min, max, fallback);
            if (clamped != parsed) {
                warnings.add("Clamped " + key + " from " + parsed + " to " + clamped + " (range [" + min + ", " + max + "])");
            }
            return clamped;
        } catch (NumberFormatException ex) {
            warnings.add("Invalid double for " + key + " ('" + val + "'); defaulted to " + fallback);
            return fallback;
        }
    }

    private static double clampDouble(double value, double min, double max, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static int clampInt(int value, int min, int max) {
        if (value < min) return min;
        return Math.min(value, max);
    }
}
