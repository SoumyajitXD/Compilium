# Compilium 1.0.0-dev.2 development checkpoint

Date: 2026-12-06. This is an incomplete experimental checkpoint, not a release.

## Verdicts

- BUILD-READY: yes for an experimental build: Java 17 compilation, resource processing, reobfuscation, production JAR verification, and automated tests passed.
- RUNTIME-READY: no for general use; the default-disabled dev.2 build completed one short isolated Forge 47.4.29 and Embeddium world smoke run only. The controller and compatibility matrix remain untested.
- PERFORMANCE-VALIDATED: no. No valid repeated A/A or A/B measurement, ablation, or overhead measurement was performed.
- RELEASE-READY: no. Overall release verdict: NO-GO.

## Changes from dev.1

- Added an experimental, single-action controller with pre/post windows, minimum duration, a cooldown, noise checks, context checks, permission gating, rollback and bounded contextual outcome estimates. Comparable observations are heuristic and cannot establish causality.
- Connected one real reversible action to the client: reduce the frequency of Compilium's own prediction updates. It never changes game visual settings and is not a claimed Minecraft renderer optimization. It requires developmentDiagnostics, adaptive.enabled and adaptive.allowDiagnosticThrottling to be true in the Forge client configuration, all false by default. Target FPS is configurable. Experiments require warmed-up, stationary, unrestricted rendering without observed GC; Oculus is gated because shader state is not yet reliably available. This is deliberately conservative and has not been qualified in game.
- Added a bounded, versioned learning store with corruption checks and atomic replacement where supported, and a coalescing background maintenance worker. Neither is wired to the runtime controller: learning is lost on restart. Do not represent the store as persistent runtime learning or the worker as a measured optimization.
- Removed the refmap declaration from the empty mixin configuration. The dev.1 JAR declared a refmap that it did not contain, as the supplied log confirmed. The production verification still requires a refmap if mixins are added; any future mixins must restore the declaration and package their generated mapping.
- Updated the benchmark runner to require an explicit Forge profile and validate version and libraries, and to refuse replacement of an existing trial or world. The external provisioner now requires an explicitly supplied Forge version instead of silently recording 47.4.22. The caller must verify the provided version.
- Updated mod version to 1.0.0-dev.2. The build continues to target Minecraft 1.20.1, Java 17, Forge 47.4.29 and Embeddium 0.3.31. No normal Minecraft installation was updated.

## Validation and runtime evidence

- `gradlew.bat test :neutral-benchmark-recorder:test verifyProductionJar --no-daemon -Dorg.gradle.jvmargs=-Xmx1536m`: passed under Java 17. Result XML: 37 tests, zero failures, errors or skips. `python -m unittest discover -s scripts/tests -v`: 22 passed. Synthetic tests do not measure game speed or compatibility.
- Supplied dev.1 log: Forge 47.4.28, Embeddium 0.3.31 and Oculus 1.8.0; client bootstrap, integrated world, Zepholume shader selection, disable and re-enable, clean shutdown recorded. There were authentication/DNS errors, an Oculus-related Embeddium taint warning and a missing Compilium refmap warning. Visual correctness, dimension changes, multiplayer and performance remain unverified.
- Isolated Forge 47.4.29 smoke: used a synthesized launch profile derived from an older profile and checked against local 47.4.29 userdev library coordinates; it is not an official installer-generated profile. The official installer download attempt returned HTTP 403. Dev.1's JAR hash matched the checkpoint, and its process bootstrapped, started the integrated world and shut down with exit code 0; recorder invalidated the capture because of a pause. Dev.2 also bootstrapped, entered the integrated world and shut down with exit code 0; the short 200-tick neutral recorder capture completed with 1,356 render intervals. The dev.2 log had no missing-refmap warning or ERROR/FATAL lines. This is a smoke run, not an A/A or A/B comparison. The dev.2 action was disabled by default.
- No current compatibility qualification of Oculus on 47.4.29 or any ModernFix, FerriteCore, ImmediatelyFast, all-mod, shader-on/off, resource reload, dimension-change or multiplayer matrix has been performed.

## Profiling inventory and rejected candidates

Existing JFR evidence is mixed startup/world generation and integrated-server activity, not representative steady-state profiling. Previously reported sampling showed noise/world generation, terrain/chunk work and OpenGL calls; it does not establish a safe mod-owned hotspot or GPU utilization. Highest priority: (1) capture steady-state render-thread and allocation profiles during normal and chunk-heavy workloads, (2) profile entity/particle/block-entity fixtures with and without the required mods, (3) quantify diagnostic overhead and controller behavior. Potential benefit and risk are unknown until those profiles exist. Generic entity/block-entity renderer pre-checks remain rejected: prior trials regressed and may conflict with special renderers and shader passes. No renderer mixin, cosmetic particle suppression, or scheduling of Minecraft tasks was introduced without evidence.

## Cleanup

No source tree, world, benchmark evidence, mod reference extract, Git history or uncommitted work was deleted or archived. A file-level CSV inventories historical source/docs/scripts/reference extracts and three benchmark/runtime roots, with content hash comparison for matching historical source paths. It is not a comprehensive cleanup of every build output or a license audit. Four historical benchmark Java files match their relocated `src/devBenchmark` counterparts byte for byte. Historical scripts and the 272 reference-extract files remain pending provenance and license review. Cleanup is incomplete.

## Remaining work

Establish an official 47.4.29 profile and a repeatable, unpaused A/A recorder protocol; collect real representative JFR and controlled benchmark data. Develop independently toggled, correctness-tested, measured core optimization candidates. Qualify the experimental action in-game and improve confounder rejection, controller overhead and rollback testing. Wire and validate persistence with complete hardware, dependency, shader and configuration invalidation, and add reset controls. Implement an actual in-game configuration screen, profiles, classifier and overlay. Complete compatibility scenarios, multiplayer, cleanup and ablation tests before any release claim.

## Artifact

`<workspace-root>\Compilium-git-integration\dist\compilium-1.0.0-dev.2.jar` — 41,148 bytes; SHA-256 `19217CFD858A2D1356D80EFFD98B91B784CC3543A9422700B7C953EBCAC8F074`. Not published.
