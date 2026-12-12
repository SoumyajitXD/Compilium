# Workload Profiling — V2 Discovery

## Status: discovery evidence is incomplete

This file distinguishes captured workloads from required V2 workloads. A JFR is not evidence for steady-state traversal merely because the client process was running.

| Workload | Status | Evidence | What it establishes | What it does not establish |
| --- | --- | --- | --- | --- |
| Quick Play world entry / mixed settling | Captured once | `run-benchmark-singleplayer/debug/client-2026-08-22-173228.jfr`, 101.837 s | Startup, world I/O, allocation burst, and mixed client/integrated-server activity | Steady-state traversal, deterministic A/A or A/B performance, CPU/GPU attribution, or a V2 candidate |
| Normal traversal | Not yet run as controlled workload | None | — | Any hotspot or performance claim |
| Chunk streaming | Not exercised | None | — | Chunk/lighting/serialization actionability |
| Entity-heavy | Historical candidate-on/off only; not V2-profiled | Retired dispatcher trials | Those pre-check implementations regressed in those trials | Entity tick/AI/collision/render ownership generally |
| Block-entity / machinery | Historical candidate-on/off only; not V2-profiled | Retired dispatcher trials | That fixed-range pre-check regressed in those trials | Ticking, capability, inventory, or render opportunity generally |
| Redstone / scheduled ticks | Not exercised | None | — | Behaviour-preserving optimization opportunity |
| GUI / HUD / text | Not exercised | None | — | Any remaining path outside ImmediatelyFast |
| Shader | Not exercised | Staged Oculus 1.8.0 payload only | Artifacts are ready for manual validation | Startup, rendering, shader correctness, or performance |

## Historical mixed-recording observations

The recording includes world entry and settling: 46.8 MB read, 23.9 MB written, 57 GC events, and 4.443 s GC duration. It must not be ranked as a steady-state performance profile. Sample prominence means sampled Java/native stack occurrence, not measured GPU time or causal cost.

| Signal | Historical prominence | Classification | What can be concluded now |
| --- | --- | --- | --- |
| `nglClientWaitSync` | 123 sampled native leaves | OpenGL synchronization/wait | Investigate call path, timing, persistence after settle, and correlation with spikes/GPU saturation. A wait can be required synchronization; do not remove it blindly. |
| `nglMultiDrawElementsBaseVertex` | 119 sampled native leaves | Indexed multi-draw submission | It is draw submission, not itself evidence of CPU/GPU synchronization. Do not infer a wait from its samples. |
| `JNI.invokePV` | 198 sampled native leaves | Generic JNI/native dispatch | Insufficiently specific; analyse resolved call paths before attribution. |
| `ConcurrentLinkedDeque.pollFirst` | 62 sampled Java leaves | Vanilla/engine queue activity | No Compilium-owned cause or repeatable workload established. |
| Chunk/world methods | 31/30/28 sampled leaves | Mixed world-entry/chunk activity | Re-profile deterministic traversal or streaming before considering action. |
| Embeddium render-list methods | 17/15/6 sampled leaves | Renderer-owned Java work | No Compilium intervention; never Mixin into Embeddium internals. |
| Integrated-server methods | 62/59/24 sampled leaves | Server work | Not a safe client-only optimization conclusion. |
| Compilium code | one execution sample; no allocation hotspot | Compilium presence only | No measurable Compilium hotspot was detected within this recording's sensitivity; this is not literal zero overhead. |

Allocation concentration was on the integrated server, worker threads, and world-entry I/O. Lock events were sparse (38 monitor-enter; 58 monitor-wait). No Forge event, capability, registry, resource-location, networking, or Compilium allocation hotspot is proven by this capture.

## Required first steady-state investigation

Normal Overworld Traversal uses the neutral recorder and the three-role CONTROL-A/CONTROL-B/TREATMENT protocol in `BENCHMARK_METHODOLOGY.md`. Capture Phase C after a roughly 30-second settle period, for 45–60 seconds of a pre-generated deterministic route. Keep JFR, recorder frames, and PresentMon telemetry separately attributable by phase and trial.

For `glClientWaitSync`, compare post-settle static-camera and traversal runs: resolve the Java/Embeddium caller, measure whether waits persist or cluster at chunk uploads/streaming, correlate them with long frames, inspect PresentMon for concurrent GPU saturation or presentation wait, and classify unresolved cases as unresolved. Neither JFR nor a multi-draw sample alone proves GPU cost.

## V2 profiling matrix (required before selection)

For every row retain the disposable world/scenario, fixed graphics/JVM fingerprint, phase markers, raw recorder output, JFR, PresentMon CSV when available, and thread-separated CPU/allocation/GC analysis.

| Workload | Deterministic steady-state phase | Required attribution |
| --- | --- | --- |
| Normal traversal | Fixed repeatable Overworld route after chunk settle | client/render/integrated-server CPU, waits, GPU/presentation telemetry, frame pacing |
| Chunk streaming | Repeatable route exposing load/unload after warm-up | chunk prepare, lighting, serializer, renderer rebuild, Forge events |
| Entity-heavy | Controlled representative entity fixture | tick, AI, collision, spatial queries, render, animation, Forge hooks |
| Block entities | Representative containers/furnaces/hoppers/signs; common modded fixture only if reproducible | tick, render, capability/inventory/event paths |
| Redstone | Deterministic circuit after settle | scheduled ticks, neighbour updates, ordering invariants |
| GUI/HUD/text | Reproducible item/recipe/container screen | GUI, font, item, overlay, allocation paths |
| Shader | Embeddium; then Oculus; then Oculus plus a chosen shader | Compatibility only until human in-world visual QA is complete |

## Noise floor

No valid V2 A/A baseline exists yet. The older alternating data cannot supply a noise floor: it evaluated retired code, used a source-loaded internal toggle, and lacks independently provisioned no-Compilium controls. V2 noise-floor result is **NOT MEASURED**.
