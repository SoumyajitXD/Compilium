package com.soumyajit.compilium.config;

import org.junit.jupiter.api.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ConfigMigrationFutureVersionTest {
    @Test
    void futureSchemaIsNotDowngradedOrModified() {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put(ConfigMigration.VERSION_KEY, ConfigMigration.CURRENT_VERSION + 1);
        input.put("general.enableAdaptive", true);
        input.put("future.option", "preserve");
        var result = ConfigMigration.migrate(input);
        assertEquals(input, result.migratedConfig());
        assertEquals(ConfigMigration.CURRENT_VERSION + 1, result.toVersion());
        assertFalse(result.changed());
        assertTrue(result.migratedKeys().isEmpty());
        assertTrue(result.initializedDefaults().isEmpty());
        input.put("future.option", "changed later");
        assertEquals("preserve", result.migratedConfig().get("future.option"));
        assertThrows(UnsupportedOperationException.class, () -> result.migratedConfig().clear());
    }

    @Test
    void olderSchemaStillMigratesAndPreservesUnknownKeys() {
        var result = ConfigMigration.migrate(Map.of("general.enableAdaptive", true, "unknown", 42));
        assertTrue(result.changed());
        assertEquals(ConfigMigration.CURRENT_VERSION, result.toVersion());
        assertEquals(true, result.migratedConfig().get("adaptive.enabled"));
        assertEquals(42, result.migratedConfig().get("unknown"));
    }
}
