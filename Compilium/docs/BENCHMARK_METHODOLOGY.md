# V2 Benchmark Methodology

## Status and scope

This is the V2 acceptance protocol. It replaces neither the historical source-loaded candidate-toggle harness nor its findings. Those recordings are discovery evidence only, not an isolated control, an A/A result, or a release benchmark.

The required recorder is a separate, neutral benchmark artifact: a distinct package namespace and JAR, no dependency on Compilium classes, no production optimization, and identical recorder source/artifact in every role. Its metadata must identify its source revision and SHA-256. It may drive the route and record frame timestamps, but must do exactly the same work in every trial.

## Three-role isolation contract

| Role | Contents | Required acceptance proof |
| --- | --- | --- |
| CONTROL-A | Minecraft 1.20.1, Forge 47.4.22, Embeddium 0.3.31, neutral recorder; no Compilium JAR/classes | Separate provisioned directory; allowlisted JAR SHA-256 manifest; mod list, startup log, configuration, mods directory, and practical class-loading evidence show no loaded Compilium production class. Metadata text that merely names Compilium is not contamination. |
| CONTROL-B | Byte-for-byte-equivalent workload to CONTROL-A, independently provisioned in another directory | Same control gates and manifest as CONTROL-A; its independent provisioning is the A/A comparison. |
| TREATMENT | CONTROL workload plus only the built production Compilium JAR | Compilium load/version proof; loaded artifact SHA-256 equals expected production JAR; no development/debug replacement JAR. |

The production Compilium JAR is absent from controls. Development classes are never substituted for the production JAR in treatment. A failed contamination gate rejects the trial automatically; it is not excluded after looking at its performance result.

`scripts/v2_benchmark.py` is the external provisioner/analyser: its `provision`
command creates roles in a fresh output directory from a supplied baseline and golden world, writes JAR
and world hashes, and applies the directory-level preflight gate. Its `order`
command emits the seeded balanced A/A or A/B sequence; its `analyze` command
rejects malformed/non-Phase-C recorder JSON and reports paired bootstrap
statistics. Post-launch loaded-mod/log checks remain required before accepting
each capture. Existing role directories and output paths overlapping either input are rejected; choose a new output directory for every experiment.

All roles fix Java 17, JVM flags and heap, OS power state, graphics driver, world copy, resource packs, shader state, resolution/window mode, GUI scale, render/simulation/entity distance, particles, mipmaps, graphics preset, VSync/FPS cap, route/camera, and recorder artifact. The provisioning script must create disposable role directories and copy the benchmark world before each experiment rather than modifying one shared run directory.

## Normal Overworld Traversal protocol

The first workload is a dedicated, pre-generated Overworld route with ordinary terrain, vegetation, some entities, some block entities, and modest geometry variation. It is not a redstone torture fixture or random human movement. The world manifest records seed, dimension, start/end coordinates, yaw/pitch, route, world-copy hash, graphics configuration, and shader state.

Every accepted trial has three separately labelled phases:

| Phase | Purpose | Primary-statistics use |
| --- | --- | --- |
| A — startup/world entry | Launch, join, and initial world entry | Excluded |
| B — settle/warm-up | Approximately 30 seconds for chunk upload, Java warm-up, texture activity, entity settling, and transient GC | Excluded |
| C — measurement | Approximately 45–60 seconds of deterministic traversal | Included only here |

Startup and warm-up telemetry may be retained for diagnosis, but never merged into Phase C performance statistics. Static-camera and traversal captures are reported separately when used to investigate synchronization behaviour.

## Ordering and A/A gate

Before interpreting treatment, execute approximately 16–20 accepted trials per A/A side when feasible, using CONTROL-A versus independently provisioned CONTROL-B. Use randomized balanced blocks (for example, alternating within each randomized pair), never a simple all-A then all-B sequence. Retain ordering, host/environment fingerprint, rejected-trial reason, and raw data.

Only after A/A establishes the noise floor may a balanced randomized CONTROL/TREATMENT experiment be interpreted. Bootstrap resampling (for example 10,000 paired resamples) quantifies uncertainty; it cannot make too few independent trials sufficient.

## Telemetry and definitions

The neutral recorder retains Phase C frame timestamps/durations, frame count, median, p90, p95, p99, p99.9 only when sample count makes it meaningful, worst frame, and long-frame counts at declared thresholds. Percentiles are computed over frametimes: a larger percentile is worse. Any reported “1% low” or “0.1% low” is a documented low-FPS equivalent derived from the slowest 1% or 0.1% of frames, not a frametime percentile mislabeled as FPS.

The analyser derives `averageFps` as frame count divided by the total elapsed time across recorded frame intervals. `onePercentLowFps` is the number of the longest ceil(1% of frame count) intervals divided by their combined elapsed time. Both are frame-cadence estimates from the recorder, not independent display or GPU timing. The `analyze --metric` option accepts either name.

The recorder is disabled by default; use `-Dneutral.benchmark.mode=stationary` to opt in. Stationary mode does not set the camera; traversal sets the view and moves forward during measurement. Both record tick-sampled start and end position and view, maximum displacement from the start, and maximum view deviation in `motionEvidence`. The analyzer requires a completed, valid session and rejects stationary runs with movement above 0.01 blocks or 0.1 degrees, duplicate files, and inconsistent start positions or directions. Tick sampling can miss movement between samples, endpoints do not prove a route, and neither mode validates entity counts, world state or other input. The modified recorder and both modes have not been qualified in Minecraft. Verify these conditions independently before accepting results, and keep recorder hashes identical across all compared runs.

JFR covers the measurement workload where practical and is analysed by thread: render, client, integrated server, workers, allocations, GC pauses, monitor/blocking events, file I/O, parking/waiting, and relevant native/JNI frames. Java execution samples do not directly measure GPU execution cost.

PresentMon capture is attempted for the Minecraft Java/OpenGL process in machine-readable CSV. Record PresentMon version, PID/swap-chain information, and available CPU-frame, CPU-busy/wait, GPU-time/busy/wait, present/display timing, dropped-frame, latency, and time-in-Present fields. A metric not available on the host/configuration is **unavailable**, not zero. Record Hardware-Accelerated GPU Scheduling state when detectable because it can limit GPU-telemetry interpretation.

The diagnostic experiment must expose engine bottlenecks: record refresh, VSync and FPS-cap configuration and avoid treating intentional frame limiting as an optimization hotspot. A capped/VSync gameplay validation, if run, is a separate experiment.

## Analysis and decision rule

For every metric report condition sample count, median, paired delta, relative delta, confidence interval, run-to-run variance, A/A noise floor, trial-order effect, warm-up/thermal drift, outliers, and background-process contamination. Correlate long frames with JFR and PresentMon evidence to classify CPU work, CPU wait, GPU saturation, presentation pacing, or unresolved cause.

An optimization may proceed only when its benefit exceeds measured A/A noise, its confidence interval supports a real and practically material improvement, tail latency/worst-frame results do not meaningfully regress, and gameplay and compatibility checks pass. Candidate-specific counters are diagnostic only and cannot substitute for end-to-end performance metrics. No benchmark detection, hidden load suppression, reduced visual quality, altered simulation, or indefinite deferral is allowed.
