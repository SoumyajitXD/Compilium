package com.soumyajit.compilium.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class ServerConfigTest {
    @Test
    void defaultsMatchOperationSingularitySpecification() {
        ServerConfig.Snapshot def = ServerConfig.Snapshot.defaults();
        assertTrue(def.serverDiagnosticsEnabled());
        assertTrue(def.serverAdaptiveLearningEnabled());
        assertEquals(40.0, def.serverTargetMspt(), 1e-9);
        assertEquals(60, def.serverSustainedOverloadTicks());
        assertEquals(60, def.serverLogCooldownSeconds());
        assertEquals(0.85, def.serverMemoryPressureRatio(), 1e-9);
        assertEquals(40, def.serverRecoveryTicks());
        assertEquals(20, def.serverWarmupTicks());

        assertTrue(ServerConfig.SERVER_DIAGNOSTICS_ENABLED.getDefault());
        assertTrue(ServerConfig.SERVER_ADAPTIVE_LEARNING_ENABLED.getDefault());
        assertEquals(40.0, ServerConfig.SERVER_TARGET_MSPT.getDefault(), 1e-9);
        assertEquals(60, ServerConfig.SERVER_SUSTAINED_OVERLOAD_TICKS.getDefault());
        assertEquals(60, ServerConfig.SERVER_LOG_COOLDOWN_SECONDS.getDefault());
        assertTrue(ServerConfig.isRestartRequired(ServerConfig.KEY_WARMUP_TICKS));
        assertFalse(ServerConfig.isRestartRequired(ServerConfig.KEY_TARGET_MSPT));
    }

    @Test
    void validateAndClampHandlesOutOfRangeAndNonFiniteValues() {
        ServerConfig.Snapshot clamped = ServerConfig.Snapshot.validateAndClamp(
                false, true, Double.NaN, -5, 99999, Double.POSITIVE_INFINITY, 0, 5000);
        assertFalse(clamped.serverDiagnosticsEnabled());
        assertTrue(clamped.serverAdaptiveLearningEnabled());
        assertEquals(ServerConfig.DEFAULT_TARGET_MSPT, clamped.serverTargetMspt(), 1e-9);
        assertEquals(ServerConfig.MIN_SUSTAINED_OVERLOAD_TICKS, clamped.serverSustainedOverloadTicks());
        assertEquals(ServerConfig.MAX_LOG_COOLDOWN_SECONDS, clamped.serverLogCooldownSeconds());
        assertEquals(ServerConfig.DEFAULT_MEMORY_PRESSURE_RATIO, clamped.serverMemoryPressureRatio(), 1e-9);
        assertEquals(ServerConfig.MIN_RECOVERY_TICKS, clamped.serverRecoveryTicks());
        assertEquals(ServerConfig.MAX_WARMUP_TICKS, clamped.serverWarmupTicks());
    }

    @Test
    void parsePropertiesRecoversFromMalformedEntriesWithWarnings() {
        ServerConfig.ParseResult res = ServerConfig.parseProperties(Map.of(
                ServerConfig.KEY_DIAGNOSTICS_ENABLED, "not-a-bool",
                ServerConfig.KEY_ADAPTIVE_LEARNING_ENABLED, "false",
                ServerConfig.KEY_TARGET_MSPT, "999.0",
                ServerConfig.KEY_SUSTAINED_OVERLOAD_TICKS, "abc",
                ServerConfig.KEY_LOG_COOLDOWN_SECONDS, "1",
                ServerConfig.KEY_MEMORY_PRESSURE_RATIO, "NaN"
        ));
        assertTrue(res.hadWarnings());
        ServerConfig.Snapshot s = res.snapshot();
        assertTrue(s.serverDiagnosticsEnabled());
        assertFalse(s.serverAdaptiveLearningEnabled());
        assertEquals(ServerConfig.MAX_TARGET_MSPT, s.serverTargetMspt(), 1e-9);
        assertEquals(ServerConfig.DEFAULT_SUSTAINED_OVERLOAD_TICKS, s.serverSustainedOverloadTicks());
        assertEquals(ServerConfig.MIN_LOG_COOLDOWN_SECONDS, s.serverLogCooldownSeconds());
        assertEquals(ServerConfig.DEFAULT_MEMORY_PRESSURE_RATIO, s.serverMemoryPressureRatio(), 1e-9);
    }

    @Test
    void loadPropertiesFileToleratesCorruptLinesAndMissingFile(@TempDir Path dir) throws Exception {
        ServerConfig.ParseResult missing = ServerConfig.loadPropertiesFile(dir.resolve("absent.properties"));
        assertFalse(missing.hadWarnings());
        assertEquals(ServerConfig.Snapshot.defaults(), missing.snapshot());

        Path file = dir.resolve("server.properties");
        Files.writeString(file, """
                # comment line
                corrupt_line_without_equals
                server.diagnosticsEnabled = false
                server.targetMspt = 32.5
                server.sustainedOverloadTicks = 90
                server.logCooldownSeconds = invalid
                """, StandardCharsets.UTF_8);

        ServerConfig.ParseResult loaded = ServerConfig.loadPropertiesFile(file);
        assertTrue(loaded.hadWarnings());
        assertEquals(2, loaded.warnings().size());
        assertFalse(loaded.snapshot().serverDiagnosticsEnabled());
        assertEquals(32.5, loaded.snapshot().serverTargetMspt(), 1e-9);
        assertEquals(90, loaded.snapshot().serverSustainedOverloadTicks());
        assertEquals(ServerConfig.DEFAULT_LOG_COOLDOWN_SECONDS, loaded.snapshot().serverLogCooldownSeconds());
    }

    @Test
    void clientCamlToggleDefaultsTrueAndMigratesSafely() {
        assertTrue(CompiliumConfig.CAML_ENABLED.getDefault());
        assertTrue(CompiliumConfigSnapshot.defaults().camlEnabled());
        var migrated = ConfigMigration.migrate(Map.of("adaptive.enabled", true));
        assertEquals(true, migrated.migratedConfig().get("adaptive.camlEnabled"));
    }
}
