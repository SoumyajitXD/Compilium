# Optimization audit — dev.11

Block-entity restrictions now preserve the original visibility result and exempt inherited custom visibility, off-screen renderers, large or non-finite bounds and configured identifiers. Lookup rules are bounded and parsed on reload. Unknown valid IDs match nothing. Custom rendering and moving structures still need game tests. The previous replacement fast path was removed; the dev.10 4.440 vs 4.407 ns/op measurement had overlapping uncertainty and does not establish a speedup. New policy overhead and allocation have not been measured.

Entity category rules and exceptions are not implemented. Leaves optimization was not added: safe model, resource-pack, shader and Embeddium meshing semantics and a verified hook remain open; no placeholder option is exposed. No runtime performance claim follows from offline checks.
