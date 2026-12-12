# Performance development report — 2026-11-03

## Verdict

Engineering: PARTIAL. Automated validation and artifact status are recorded below. Minecraft runtime: NOT TESTED. Performance improvement: NOT MEASURED. Release readiness: NO-GO. No isolated before/after result or valid A/A noise floor exists, so no FPS, frame-time, allocation, MSPT, or TPS gain is claimed.

## Architecture and dependency

The Forge 1.20.1 client mod uses Java 17, Forge 47.4.22 and Embeddium 0.3.31 as a development runtime dependency; its production metadata requires Embeddium [0.3.31,0.4). Embeddium is not bundled. No production performance mixin is currently active. `general.developmentDiagnostics` is off by default; benchmark machinery requires an explicit development property. This client-only mod cannot substantiate server optimization claims.

Previous entity pre-check trials reported zero rejections across 1,622,430 evaluations and about 2.75% worse median frame time; block-entity range pre-check trials reported about 44,000 rejections but 5.27% worse median frame time. These were small source-toggle discovery experiments, not isolated release comparisons. Particle admission, empty-particle rendering and lightmap caching were removed or rejected for insufficient safety and benefit evidence. The mixed world-entry JFR saw one Compilium execution sample and no Compilium allocation hotspot; this is not a steady-state profile and does not establish zero overhead. See RELEASE_VALIDATION.md and WORKLOAD_PROFILING.md for details.

## Changes and inventory

- The diagnostics switch now gates the per-render-end clock read. Disabling diagnostics resets the bounded recorder on the render thread, so re-enabling does not record the intervening pause as one frame. This is a small overhead correction, not a measured gameplay optimization.
- The separate neutral recorder retains stalls of ten seconds or more. Its analysis rejects invalid timestamps and inconsistent counts/percentiles. Provisioning refuses existing roles and source overlap, and contamination detection recognizes its own namespace. Regression tests cover these cases. These are measurement integrity improvements, not evidence of a gameplay gain.
- Enabled: Forge client event integration. Optional/off by default: frame-time diagnostics. Explicit development only: benchmark controller and separate neutral recorder. No gameplay, rendering, memory or tick performance module is enabled. Retired candidates remain rejected; no new experimental Minecraft hook was added.

## Research and ownership

Embeddium owns terrain rendering and parts of immediate rendering: https://github.com/FiniteReality/embeddium. ImmediatelyFast batches immediate rendering, including GUI, text, entities and particles: https://github.com/RaphiMC/ImmediatelyFast. ModernFix targets load time and memory: https://github.com/embeddedt/ModernFix. FerriteCore targets retained memory in block states and models: https://github.com/malte0811/FerriteCore. spark supplies CPU and allocation profiling: https://github.com/lucko/spark. These surfaces may overlap; applicability and actual installed versions must be checked per test stack. No third-party implementation was copied.

## Benchmark and compatibility status

Forge-only, Embeddium-only, existing Compilium, improved Compilium, and optimization-stack comparisons were not run. Exploration, complex terrain, entities, particles, traversal, redstone/block entities, GUI/text, and shader scenarios remain unmeasured. No average/median FPS, 1% lows, P95/P99, CPU, GC, allocation or uncertainty results are available for an isolated comparison. Older reciprocal-percentile FPS labels do not represent averages of the slowest frames and must not be used as 1% lows.

The documented protocol requires identical neutral recorder artifacts, independently provisioned CONTROL-A, CONTROL-B and TREATMENT, fixed world and settings, warmup, repeated balanced randomized runs, and an A/A noise floor before interpretation. Phase-C route validity and production-JAR load must be independently verified. See BENCHMARK_METHODOLOGY.md. Java compilation does not prove Forge launch, Oculus shaders, modded block entities, multiplayer, visual correctness, dedicated-server behavior or extended stability. None were tested this session.

## Next priorities

1. Provision authenticated, isolated instances and an immutable pre-generated world with validated routes; record matching mod/JVM/graphics fingerprints and neutral-recorder hashes.
2. Establish A/A noise and compare Embeddium alone to the exact production JAR over repeated runs, measuring frame-time distributions, GC and allocation; separately profile integrated-server ticks where relevant.
3. Profile each representative workload after settling with spark/JFR and correlate CPU work, GPU/presentation waits and frame spikes. Select only a repeatable, material, independently owned bottleneck; validate any candidate against the established optimization stack and Oculus.
4. Perform actual client world entry, visual, multiplayer and compatibility checks before any release claim.

## Version control

The supplied project and its parents are not a Git checkout. No branch or commit could be made without initializing a new unrelated repository. No history was changed or published.

## Validation performed in this session

- Python benchmark suite: 11 tests passed, including long-stall retention, malformed telemetry, control contamination and output-preservation checks.
- Java 17 standalone `javac`/`java` check of `FrameTimeRecorder`: passed sample and reset assertions. This is not the Forge/JUnit suite.
- Gradle build and JUnit suite: FAILED before compilation at dependency resolution. An online run stalled in an HTTPS read and was stopped; offline mode reported uncached artifacts including ICU4J, fastutil and LWJGL. A bounded online retry did not complete and was stopped. Default Java was 25; retries selected installed Java 17 explicitly.
- No new development JAR was produced or inspected. The older `build/libs/compilium-1.0.0.jar` predates this work and is not the requested artifact. Existing build output was preserved; a separate build directory was requested for this session.
- Minecraft runtime, compatibility matrix, and performance comparisons: NOT TESTED. Fix dependency access, run the complete Gradle and JAR checks, then execute the isolated runtime protocol before claiming any benefit.
