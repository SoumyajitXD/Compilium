package com.soumyajit.compilium.diagnostics;

import java.util.Collection;
import java.util.List;

/** Small additive F3 section; vanilla and other mods retain their existing lines. */
public final class DebugInfoPresentation {
    private DebugInfoPresentation() { }

    public static void appendRendererSection(List<String> lines, String version, boolean modified,
                                             boolean reduced, Collection<String> rendererDetails) {
        appendRendererSection(lines, version, modified ? List.of("other mods") : List.of(), reduced,
                null, null, rendererDetails);
    }

    public static void appendRendererSection(
            List<String> lines,
            String version,
            Collection<String> taintingMods,
            boolean reduced,
            String adaptiveStatus,
            String shaderStatus,
            Collection<String> rendererDetails
    ) {
        lines.add("");
        lines.add("Compilium Renderer (" + version + ")");
        if (reduced) return;
        if (taintingMods != null && !taintingMods.isEmpty()) {
            lines.add("Renderer mixins: modified by " + String.join(", ", taintingMods));
        }
        if (adaptiveStatus != null && !adaptiveStatus.isEmpty()) {
            lines.add(adaptiveStatus);
        }
        if (shaderStatus != null && !shaderStatus.isEmpty()) {
            lines.add(shaderStatus);
        }
        lines.addAll(rendererDetails);
    }
}
