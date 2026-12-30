# Remaining work

## Qualification blockers

1. Complete or explicitly validate deferrals for Fabric/NeoForge-to-Forge porting and full applicable upstream coverage. Current IF and FC downloads target different Minecraft/loader versions.
2. IF universal batching, GUI/HUD/entity/particle/map batching, atlas resizing, sign buffering and full resource lifecycle require renderer ownership and ordering tests across Oculus and other renderer extensions.
3. FC fast state/property lookup requires a compatible implementation for 1.20.1's ImmutableMap-based StateHolder ABI. Deduplication of mutable arrays, baked quads and voxel-shape internals requires identity/mutation proof. Default-off model sides requires modded list validation.
4. MF completion spans the remainder of 99 inventoried groups. Early loader, resource loading, world/server, model loading and memory features must be integrated incrementally; preserve original defaults, exclusions and fallback semantics.
5. Execute deeper class-linkage/loader transformation verification using genuinely server-stripped local classpaths and validate all Mixin/AT/service interactions before candidate qualification. Current denied-class fixture verifies a limited boundary.
6. Test all new common transforms' registry, state, world and resource lifecycle semantics, and real cross-module standalone combinations. Complete Forge 47.4.32 target validation.
7. Implement safe applicable upstream option migration, more complete configuration interface/diagnostics and restart requirement representation. Avoid modifying original standalone configs.
8. Complete representative memory/allocation and rendering/loading benchmarks; use comparable upstream standalone groups where safe. The synthetic fixtures establish limited mechanisms only.
9. Complete final redistribution/source correspondence review as new modules are added.
10. Complete offline gates before exporting an installable candidate, then execute manual client/server plans at the user's discretion.

The current code passes available offline build suites and includes meaningful integrations from all three projects. It remains a recoverable development checkpoint. No candidate is installed, published or presented as fully integrated.
