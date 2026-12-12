# Benchmarking

The primary comparison is **A: Forge 47.4.22 + Embeddium 0.3.31** versus **B: A + Compilium**. Vanilla/Forge may be recorded for context but must never be credited to Compilium.

For each run record render distance, resolution, graphics settings, JVM/heap flags, world seed/mod list, warm-up duration, capture duration, average FPS, median/95th/99th frame time, equivalent 1% low, spike count, allocation/GC observations, and CPU hotspot evidence. Compare normal exploration, dense forest, village, entity-dense, block-entity-dense, particle-heavy, stationary GPU-bound, CPU-bound low-distance, and traversal scenes.

The current bounded recorder is local-only development infrastructure, not an automated benchmark or telemetry. It neither teleports the player nor provisions entities, block entities, or a world. Its JSON identifies this honestly as an `unprovisioned-client-render-window`; it must not be presented as a workload benchmark. No Compilium performance figure exists until comparable A/B captures are collected.

## Singleplayer Quick Play lab

`runClientBenchmarkSingleplayer` is an isolated ForgeGradle client run. It starts with `--quickPlaySingleplayer CompiliumBenchmark` in `run-benchmark-singleplayer`, so it does not require title-screen input, a localhost connection, or the dedicated-server handshake. The disposable `CompiliumBenchmark` save is seeded from the local benchmark server's known-good world and is ignored by Git together with all benchmark runtime output.

`runClientBenchmarkSingleplayerJfr` is the same isolated run with Minecraft's `--jfrProfile` flag. It begins a recording, but a JFR becomes usable evidence only after the client has entered the world, completed a controlled scenario, shut down cleanly, and the resulting file has been inspected with render and server threads separated.

This run requires the integrated server before its bounded recorder starts. Its one `Compilium benchmark world ready` log entry records the dimension, integrated-server state, and expected save folder; a menu, missing player, or remote connection cannot create a result. A written JSON result includes the same run identity fields. It still does **not** prove a deterministic gameplay workload, JFR capture, or A/B performance outcome: scenario setup, chunk-settle confirmation, JFR attachment, and interleaved trials remain required.

## Current execution status

The old six-trial discovery results are retained in `docs/RELEASE_VALIDATION.md`
as negative evidence; they removed the entity and block-entity hooks rather
than validating them. Candidate-on/off development suites must use the
balanced runner (`python scripts/run_interleaved_suite.py <scenario> <pairs>
<seed>`), with at least six pairs. Its camera guard and environment fingerprint
reject movement-contaminated or mismatched trials, and its bootstrap interval
makes small effects explicitly neutral when uncertainty overlaps zero.

The current Gradle runner loads Compilium source in both states, so it is not
the release control. A release suite must launch an isolated no-Compilium
Forge + Embeddium control alongside an otherwise-identical production-JAR
treatment, fingerprinting artifact hashes, JVM arguments/heap, VSync/FPS cap,
window mode, resource packs, shader state, world/seed, and scenario state.

The available quick-play JFR is world-entry evidence, not a substitute for an
in-world stress-scene profile. Capture a fresh JFR separately for each targeted
workload and report allocation/GC and render-thread attribution alongside raw
JSON trials. Do not run a treatment suite until an actual production candidate
exists: Compilium currently has no enabled performance optimization.
