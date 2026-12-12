# Release Validation - Compilium V1.0.0 / V2 Discovery

## Verdict

**V1.0.0 READY: NO**

**V2 ARCHITECTURE VERDICT: V2 DIRECTION NOT YET PROVEN.** The current pass
does not promote the old JFR or historical candidate toggles to V2 evidence;
see `WORKLOAD_PROFILING.md`, `OPTIMIZATION_OWNERSHIP_MATRIX.md`, and
`ARCHITECTURE_V2.md`.

Embeddium is the mandatory renderer baseline. The inspected gameplay JFR does
not identify a Compilium-controlled bottleneck, and every previously enabled
render intervention was either regressive or lacked sufficient safety and
benefit evidence. The current production code therefore contains no enabled
performance optimization. A release as a performance mod would be unsupported.

## Supported runtime and benchmark contract

`src/main/resources/META-INF/mods.toml` requires client-side Embeddium
`[0.3.31,0.4)`. A Forge-only runtime cannot load Compilium and is not a
supported configuration or release blocker.

The only valid release comparison uses independently provisioned roles:

| State | Runtime |
| --- | --- |
| CONTROL-A | Minecraft 1.20.1 + Forge 47.4.22 + Embeddium 0.3.31 + neutral recorder; no Compilium JAR/classes |
| CONTROL-B | Independently provisioned CONTROL-A-equivalent instance |
| TREATMENT | Same workload plus the exact built Compilium production JAR |

All fixed variables must include Java 17, JVM flags and heap, disposable world
and seed, resource packs and shader state, resolution/window/VSync/FPS cap,
render and simulation distances, camera scenario, warm-up, and measurement
duration. The new protocol requires a neutral recorder artifact which does not
depend on Compilium and is byte-identical in all roles. It records Phase A
startup/world entry, Phase B settle, and Phase C measurement separately; only
Phase C is compared. Establish CONTROL-A versus CONTROL-B A/A variation first
(targeting roughly 16–20 accepted trials per side when feasible), then use
balanced randomized CONTROL/TREATMENT ordering, paired deltas, and a
10,000-round paired-bootstrap 95% interval. Bootstrap iteration count does
not cure too few independent trials.

No post-cleanup B suite exists because there is no production optimization to
test. Running A/B with identical behavior would measure noise, not value. The
existing Gradle runner is candidate-on/off infrastructure only: both states
load Compilium source, so it cannot be called the A release control.

## Existing evidence

### Rejected experiments

| Candidate | Evidence | Decision |
| --- | --- | --- |
| Entity dispatcher pre-check | 1,622,430 evaluations, zero rejections, about +2.75% mean median-frame-time regression | Deleted. Work had already passed upstream visibility/collection. |
| Block-entity fixed-range pre-check | About 44,000 rejections per trial, but about +5.27% mean median-frame-time regression | Deleted. Avoided calls did not outweigh added coordinate/bookkeeping work. |
| Particle creation admission | No controlled saturation result and no Oculus 1.8.0 shader-on visual proof | Deleted. |
| Empty particle render / lightmap cache | JFR occurrence only; incomplete state/shader invalidation proof | Rejected; no Mixin added. |

These historical discovery results are not release benchmarks. They used a
weaker three-pair serial protocol and do not establish confidence intervals.

### Gameplay JFR: 2026-08-22

Recording: `run-benchmark-singleplayer/debug/client-2026-08-22-173228.jfr`;
102 seconds, Forge 47.4.22, Embeddium 0.3.31, Java 17. It is a Quick Play
world-entry/mixed capture, not a controlled stress scene. It contains 2,284
execution samples, 10,639 allocation samples, 57 GC events, and approximately
4.36 seconds / 4.36% GC duration. Server ticks had p50 4.89 ms, p99 46.26 ms,
and a 105.18 ms maximum; load/settle work prevents interpreting those values as
steady gameplay MSPT.

| Rank | Method/path | Prominence | Owner | Safe Compilium influence? | Compatibility risk | Decision |
| --- | --- | --- | --- | --- | --- | --- |
| 1a | LWJGL `JNI.invokePV` | 198 sampled native leaves | Generic JNI/native dispatch | No conclusion | High | Resolve the caller before attribution. |
| 1b | `nglClientWaitSync` | 123 sampled native leaves | OpenGL synchronization/wait | No | High | Investigate post-settle call path and CPU/GPU/presentation correlation; do not remove synchronization blindly. |
| 1c | `nglMultiDrawElementsBaseVertex` | 119 sampled native leaves | Indexed multi-draw submission | No | High | Do not treat draw submission as a synchronization primitive or infer a GPU wait. |
| 2 | `ConcurrentLinkedDeque.pollFirst` | 62 sampled Java leaves | Vanilla/engine queues | No proven local cause | Medium | No candidate. |
| 3 | `ClientChunkCache.isValidChunk`, `PalettedContainer.get`, `LevelReader.getNoiseBiome` | 31 / 30 / 28 | Vanilla world/chunk | No | High | Requires workload-specific profile, not a generic hook. |
| 4 | `Frustum.cubeInFrustum`, Sodium `ChunkRenderList` iterator, `RenderSectionManager.tickVisibleRenders` | 17 / 15 / 6 | Embeddium renderer | No | High | Embeddium-owned; do not Mixin into internals. |
| 5 | `FluidState.isRandomlyTicking`, `DistanceManager...runAllUpdates`, `ServerChunkCache.tickChunks` | 62 / 59 / 24 server samples | Integrated vanilla server | No client-only safe path | High | Not a Compilium client-render optimization. |
| 6 | `Compilium` methods | 1 execution sample; no allocation hotspot | Compilium | No measurable Compilium hotspot detected within this recording's sensitivity | Low | Cleanup retained; this is not proof of literal zero overhead or a selling point. |

Allocation reporting estimates 86.33 MB/s during this world-entry run. The
largest thread allocation rates were the integrated-server and worker threads;
the recording also read 46.8 MB and wrote 23.9 MB of world/runtime data.
Neither establishes a Compilium allocation hotspot. Lock events were sparse
(38 monitor-enter and 58 monitor-wait events) and do not demonstrate a
Compilium synchronization issue. JFR Java samples do not directly measure GPU
execution cost; PresentMon must be analysed with the controlled workload to
separate CPU work, wait, GPU saturation, and presentation pacing. No selected hotspot meets the required
materiality, ownership, safety, and benchmarkability criteria.

## Compatibility

No render Mixin or production render optimization remains. This eliminates the
retired entity, block-entity, and particle intervention risk, but it does not
prove a future optimization compatible with Oculus. Exact Oculus 1.8.0
production-JAR validation remains outstanding.

Required isolated matrix: Forge 47.4.22, Embeddium 0.3.31,
`oculus-mc1.20.1-1.8.0.jar`, and the built Compilium JAR. Automate hashes,
mod discovery, classloading/mixin/renderer-log scans, startup, and world entry
where the launcher permits. A human must then select a shader and inspect a
rendered world; without that step the correct status is **VISUAL QA - OPERATOR
ACTION REQUIRED**.

The exact Oculus file is staged at
`validation/oculus-1.8.0/mods/oculus-mc1.20.1-1.8.0.jar`; its SHA-1 is
`984f774e71790deaec674c7587bd24e0711871b2`, matching the released artifact.
The staging payload contains that file, Embeddium 0.3.31, and the current
production JAR. Archive metadata exists for all three, but no independent
Forge client installation was available to launch the production JAR. Runtime
result: **dependency/artifact staging passed; startup, world entry, renderer,
shader selection, and visual QA not performed**.

## Current direction

Do not add more generic dispatcher, particle, lightmap, or Embeddium-adjacent
mixins. Postpone V1.0.0 and redesign around one narrowly defined problem that a
representative Forge + Embeddium profile proves Compilium can influence. Only
then implement one minimal candidate and run the valid paired A/B suite.
