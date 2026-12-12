# Reconstruction research and qualification checkpoint — 2026-12-06

This document records research and the state of the available evidence. It is not a certification of this build, a claim of compatibility, or an in-game performance result.

## Existing evidence and preservation

The November 4 checkpoint in `BENCHMARK_QUALIFICATION_2026-11-04.md` records partial recorder qualification and no A/A or A/B measurements. Its `benchmark-qualification-20261104/SETUP.md` describes unlaunched staging, not benchmark results. The later `benchmark-live-qualification/runs` contains separate diagnostic and smoke evidence: `smoke_qual2` and `smoke_qual4` contain stationary recorder outputs marked COMPLETE and sessionValid, with 600 motion samples and 200 settle/600 measurement ticks; `smoke_qual3` was invalidated for a pause before measurement. These are individual recorder smoke captures, not repeated randomized treatment comparisons, and their own validity flags do not by themselves establish the protocol's complete external qualification. The November 4 checkpoint describes a 1,200-sample qualification protocol. The current `scripts/v2_benchmark.py` instead checks that motion samples equal the recorded `measurementTicks`, so it accepts 600-sample files; this is a validator capability, not evidence that the older full protocol was met. The logs and JFR files should be preserved for further investigation. The recorder samples render-event cadence on the CPU, not direct GPU frame execution time.

The current Python validator was run against all three JSON files during this review. It accepted `smoke_qual2` (7,946 frame intervals, elapsed 265.402 FPS, P99 11.2942 ms) and `smoke_qual4` (7,216 intervals, 240.984 FPS, P99 13.3391 ms); it rejected `smoke_qual3`, which has zero frames and reports `paused`. These are separate short control-only smoke observations, not comparable treatment results or evidence of a Compilium improvement. The reported numbers are preserved here only to identify the captures and their variability, not as performance qualification.
Preserve both benchmark roots, isolated instance metadata and configuration, raw recorder outputs, logs, JFR recordings, staged saves, world templates, and the runtime-qualification directory. These are unique or potentially useful experimental evidence. Preserve the existing PresentMon executable in `tools/presentmon/2.5.1` and the neutral recorder and scripts in the source tree. No evidence of repeatable A/B performance gains has been established by this inspection. Do not delete or replace any existing world or normal Minecraft installation. Before future cleanup inventory exact paths, identify owners and duplicates, retain recoverable unique files and verify intended targets.

## Upstream findings and boundaries

- [Embeddium](https://github.com/FiniteReality/embeddium) already includes a terrain renderer and immediate-mode rendering optimizations. Treat its internals as owned by Embeddium; a second generic batching or chunk scheduler needs a demonstrated integration and measured benefit.
- [Chloride](https://modrinth.com/mod/chloride/) identifies itself as the successor to Embeddium++, documents overlap with Embeddium Extra, and states its newer extended settings API is not available on 1.20.1. A standalone screen is safer than assuming that API exists.
- [ModernFix](https://github.com/embeddedt/ModernFix) targets startup, world load, memory and other fixes; [FerriteCore](https://github.com/malte0811/FerriteCore/blob/26.1/summary.md) documents shared structures and model-memory reduction. This summary describes a newer branch and is architectural context, not proof of exact 1.20.1 behavior.
- [ImmediatelyFast](https://github.com/RaphiMC/ImmediatelyFast) targets immediate rendering, text and framebuffer work. Avoid redundant changes without version-specific profiling and tests.
- [Entity Culling](https://github.com/tr7zw/EntityCulling) describes asynchronous visibility and entity/block-entity whitelists. [More Culling](https://github.com/FxMorin/MoreCulling) targets multiple forms of visibility culling. Culling must preserve custom render bounds, visual effects and shader shadow passes; duplicating these systems is not intrinsically beneficial.
- [Dynamic FPS](https://github.com/juliand665/Dynamic-FPS) is a background-resource policy, not evidence of foreground rendering efficiency. Render-distance or cosmetic reductions must be explicitly disclosed as quality trade-offs.
- [PresentMon](https://github.com/GameTechDev/PresentMon) reports reduced instrumentation for typical OpenGL `Other` runtime captures: CPUFramePacingStall is zero and CPUFrameTime can be less accurate. Do not interpret unavailable or approximate fields as precise GPU bottleneck evidence. Use independent frame timestamps and JFR, and record tool versions and privilege limitations.

These upstream descriptions identify overlap and potential hazards; they do not establish compatibility of any particular Compilium build. Versions and exact feature interactions must be checked against the actual installed artifacts. A startup success does not validate rendering under Oculus, shader reload, shadow pass, translucency, resource reload, dimension transition, or modded entity rendering.

## Controlled comparison protocol

For every run record hashes and versions of the game, Java, Forge, Embeddium, Compilium, recorder, other mods and shader pack; identical JVM options, display resolution, render settings, world snapshot, camera route, warm-up and machine conditions. Use disposable instances and worlds, never user production saves. Capture startup logs, raw frame intervals, controller decisions and any settings changes. Randomize or interleave runs and begin with at least three valid repetitions per lane; increase repetitions when variability obscures the result. Run A/A first to characterize noise and recorder overhead. Use separate cold and warmed comparisons and report invalid runs with reasons.

| Lane | Mods | Compilium mode |
|---|---|---|
| A | Forge + Embeddium | Absent |
| B | A + Compilium | Quality preserving |
| C | A + Compilium | Adaptive, permitted actions disclosed |
| D | A + ModernFix + FerriteCore + ImmediatelyFast | Absent |
| E | D + Compilium | Quality preserving |
| F | D + Compilium | Adaptive, permitted actions disclosed |
| G | D + Oculus | Absent |
| H | G + Compilium | Quality preserving |
| I | G + Compilium | Adaptive, permitted actions disclosed |

Add separately attributed smoke lanes for each compatibility mod. Exercise representative overworld, entity, block-entity, particle, chunk-loading, camera-motion, modded, long-running and shader-active workloads. Verify actual shader activation rather than merely Oculus presence. For module ablations change one feature at a time. Compare adaptive visual settings separately; never label reduced visual quality as a pure optimization.

For frame intervals in milliseconds, define elapsed-time average FPS as `1000 * intervalCount / sum(intervals)`. The current validator uses nearest-rank order statistics, `sorted[ceil(N * p) - 1]`, for median, P95, P99 and P99.9 (the latter checked when at least 1,000 intervals are present); retain raw intervals for recomputation. Define 1% low FPS as `1000 / mean(slowest ceil(0.01 * N) frame intervals)` and 0.1% low likewise with `ceil(0.001 * N)`; report N and handle small samples cautiously. State a fixed stutter criterion and duration, and report its rate along with CPU, memory, allocations and GC where actually measured. Report run-level variability and uncertainty; a synthetic trace only validates algorithms, not in-game FPS.

## Qualification and next steps

No current reconstruction build has been established as runtime-, performance-, or release-ready by this research. Preserve existing evidence and first validate the recorder and actual build in an isolated instance, then perform A/A noise checks before A/B qualification. Complete focused shader-enabled and shader-disabled compatibility scenarios and test each meaningful action's rollback and overhead. A competitive gain and an overhead below one percent remain targets, not results. Synthetic learning tests and successful packaging do not substitute for runtime or performance qualification.
