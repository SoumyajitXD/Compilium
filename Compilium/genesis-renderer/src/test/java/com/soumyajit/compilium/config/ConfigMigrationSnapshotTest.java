package com.soumyajit.compilium.config;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ConfigMigrationSnapshotTest {
    @Test
    void snapshotDoesNotAliasMutableExemptionLists() {
        var exemptions = new ArrayList<>(List.of("example:thing"));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("rendering.entityDistanceExemptions", exemptions);
        var result = ConfigMigration.migrate(input).migratedConfig();
        exemptions.add("example:later");
        assertEquals(List.of("example:thing"), result.get("rendering.entityDistanceExemptions"));
        assertThrows(UnsupportedOperationException.class, () ->
                ((List<Object>) result.get("rendering.entityDistanceExemptions")).add("example:mutation"));
    }

    @Test
    void futureSchemaRetainsUnknownNestedDataWithoutAliasing() {
        var nestedList = new ArrayList<>(List.of("preserved"));
        var nested = new LinkedHashMap<String, Object>();
        nested.put("items", nestedList);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put(ConfigMigration.VERSION_KEY, ConfigMigration.CURRENT_VERSION + 1);
        input.put("future", nested);
        var result = ConfigMigration.migrate(input);
        nestedList.clear();
        nested.put("new", true);
        assertFalse(result.changed());
        assertEquals(Map.of("items", List.of("preserved")), result.migratedConfig().get("future"));
        assertThrows(UnsupportedOperationException.class, () ->
                ((Map<Object, Object>) result.migratedConfig().get("future")).put("new", true));
    }
}
