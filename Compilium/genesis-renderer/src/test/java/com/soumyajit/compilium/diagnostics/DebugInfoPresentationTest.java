package com.soumyajit.compilium.diagnostics;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DebugInfoPresentationTest {
    @Test
    void restrictedViewPreservesExistingLinesAndOmitsRendererDetails() {
        var lines = new ArrayList<>(List.of("Minecraft", "Other mod"));
        DebugInfoPresentation.appendRendererSection(lines, "1.0", true, true, null);
        assertEquals(List.of("Minecraft", "Other mod", "", "Compilium Renderer (1.0)"), lines);
    }

    @Test
    void detailedViewKeepsExistingLinesAndReportsModificationsWithoutDiscardingDiagnostics() {
        var lines = new ArrayList<>(List.of("Minecraft", "Other mod"));
        DebugInfoPresentation.appendRendererSection(lines, "1.0", true, false, List.of("Geometry Pool: 1 MiB"));
        assertEquals(List.of("Minecraft", "Other mod", "", "Compilium Renderer (1.0)",
                "Renderer mixins: modified by other mods", "Geometry Pool: 1 MiB"), lines);
    }

    @Test
    void unmodifiedRendererDoesNotClaimMixinsWereModified() {
        var lines = new ArrayList<String>();
        DebugInfoPresentation.appendRendererSection(lines, "unknown", false, false, List.of());
        assertEquals(List.of("", "Compilium Renderer (unknown)"), lines);
    }
}
