# Performance research — Forge 1.20.1 baseline

## Source-level boundary

Embeddium 0.3.31 is based on Sodium 0.5.8 and already supplies a rewritten terrain renderer plus immediate-mode rendering optimizations used by entities, GUIs, and block entities. Compilium therefore does not replace terrain meshing, chunk visibility, OpenGL buffers, worker scheduling, or Embeddium immediate-mode infrastructure. This initial pass has no direct Embeddium internal hook.

## Candidate classification

| Area | Classification | Initial conclusion |
| --- | --- | --- |
| Terrain/chunk renderer | Already handled by Embeddium | Do not compete; source/profiler evidence would be required for any integration. |
| Immediate-mode entity, GUI, block-entity rendering | Already materially handled by Embeddium | Avoid renderer rewrites and unmeasured state changes. |
| Entity render visibility/name/shadow work | Potential Compilium target | A pure strict-distance policy is unit-tested but intentionally not attached to Minecraft; exact owner and cost still need profiler capture. |
| Block entity render dispatch | Potential Compilium target | Safe only with renderer/frustum lifecycle evidence, especially for modded renderers. No hook yet. |
| Particle visibility/adaptive budget | Requires runtime profiling | A policy could preserve semantics only if non-critical cosmetic particles are explicitly classified; do not hard-cap now. |
| GUI text/layout | Requires runtime profiling | Screen-specific, and generic caching risks stale text. |
| Allocation hot paths | Vanilla bottleneck possible | Inspect allocation profiler rather than introduce broad pooling. |
| Amortised non-render maintenance | Potential Compilium target | Must have strict budget and documented thread/lifecycle ownership. |
| Entity/block entity ticking/networking/resource reload | Unsafe/not worth touching initially | Correctness and compatibility risk outweigh speculative gain. |

## Existing addon landscape

Chloride is an overlapping renderer-side optimisation addon, reported to include entity/block-entity culling. This project records it as overlapping rather than incompatible and gates future duplicate culling experiments when detected. Its implementation is not copied. Sodium Extra is relevant only to the future Fabric product surface.

## Evidence required before enabling a renderer experiment

Capture a baseline flamegraph/allocation profile, identify the exact method and lifecycle phase, reproduce a scene, state the semantic invariant, measure A/B frame-time percentiles, and test Embeddium plus representative render mods. A named `Fast*` class is not evidence.

## 2026-08-15 execution result

No rendering optimisation was enabled and no target was selected. The first `runClient` attempt was blocked while ForgeGradle downloaded assets (`minecraft/lang/ro_ro.json` timed out); the resumed launch then exposed a userdev-only Embeddium reference-map mismatch: its SRG reference-map entry for `GuiGraphics.m_280159_` was not being remapped to the Mojmap `blit` method. Development runs now set `mixin.env.remapRefMap=true` and point at ForgeGradle's generated `build/createSrgToMcp/output.srg`; this lets Embeddium 0.3.31 start without altering Embeddium code.

The development client subsequently reached its title screen, logged Embeddium post-launch OpenGL checks, and logged Compilium bootstrap. Controlled world entry was not possible because the available desktop automation could capture but could not activate the Minecraft window. Consequently, no meaningful gameplay JFR recording, hotspot ranking, runtime hook, or A/B benchmark exists. The strict-distance policy remains unhooked by design.
