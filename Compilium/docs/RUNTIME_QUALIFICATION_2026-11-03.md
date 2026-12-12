# Runtime qualification and benchmark preparation — 2026-11-03

## Verdict

Minecraft runtime: **PARTIAL**. Visual correctness: **PARTIAL**. Mod
compatibility: **PARTIAL**. Performance: **NOT MEASURED**. Release: **NO-GO**.
The manual session demonstrates client bootstrap and a single-player world on
the tested configuration, but the log does not record the JAR hash at launch.
No performance improvement or broad compatibility is established.

## Session and artifact evidence

The 16:06:43–16:12:50 local-time `latest.log` records Minecraft 1.20.1,
Forge 47.4.28, Microsoft Java 17.0.15, Intel UHD Graphics 730 and OpenGL
4.6 (driver 32.0.101.7085). The discovered mod files were Compilium 1.0.0,
Embeddium 0.3.31, Oculus 1.8.0 and a skin/cape mod 1.32. The game included
Minecraft and Forge; bundled libraries are not additional independent tests.
This was not an Embeddium-only benchmark. Shaders were disabled at startup;
view and simulation distances changed during the session.

The installed `compilium-1.0.0.jar` and the checkout's
`build/libs/compilium-1.0.0.jar` both currently hash to
`BD5B43CE78E97286CE0342819F42B28F6516C649D2D86864ABFE27BD6E4DC4B2`
and are 21,158 bytes. The log identifies the installed filename and records
Compilium's client bootstrap. Neither an independent hash at launch nor proof
that the installed file was unchanged since capture is available. A copy of
the previous artifact remains under `../runtime-qualification-20261103/preserved/`.

| Observation | Evidence | Confidence and verdict |
| --- | --- | --- |
| Production-named JAR discovered; Compilium client bootstrapped | `latest.log` lines 22, 107; current installed and build hashes | High for bootstrap; artifact identity probable, not independently proven at launch |
| Menu and world entry | `latest.log` lines 150–153, 349; screenshots saved during world session | High for single-player world entry; menu transition inferred |
| World rendering | `2026-11-03_16.11.40.png` | Terrain, water, entities and explosion particles appear in a world scene; no obvious missing textures or geometry in this frame. Broader visual correctness remains partial |
| World session and exit | Join 16:08:08, screenshots 16:10–16:12, save/exit 16:12:33–36, client stopping 16:12:50 | High for a short session and normal logged shutdown; continuous play and long-term stability unproven |
| Diagnostics | Bootstrap line 107, config lines 116–118 | Disabled by default; interactive diagnostics not verified |
| Frame time or speedup | No relevant recording in checked instance or project output locations | Not measured; no A/A or A/B comparison |

Screenshot filenames and save events match the session; one logged screenshot
at 16:12:23 was not found in the screenshot directory. The examined frame's F3
overlay shows 109 FPS, an instantaneous observation rather than a benchmark.
Static frames cannot establish smoothness, absence of intermittent artifacts,
or performance.

## Log findings

Authentication returned HTTP 401 and the Realms availability request returned
HTTP 504 and a malformed-response error. Single-player world entry succeeded;
authenticated or multiplayer functionality is not established. Embeddium
reported Oculus mixing into its internals and withdrew support guarantees;
Oculus also disabled several Embeddium mixins by rule. This is a compatibility
risk, not a demonstrated crash. Missing optional Mekanism and Fabric classes,
configuration default corrections, missing sound events, and a shader sampler
warning were logged without a demonstrated blocking consequence. Texture atlases
and sound initialized. No Compilium-specific exception or failed Compilium
mixin was identified. The session does not establish a compatibility matrix.

## Profiling and next manual test

No usable neutral-recorder result, JFR, spark profile, F3+L output, or comparable
frame-time telemetry was found in the checked locations. No bottleneck can be
ranked, and no new production optimization is justified. Previously rejected
entity and block-entity pre-checks remain rejected. Existing Java 17 build,
reobfuscation, 11 Java tests and 12 Python tests passed before this manual test;
the production JAR was not rebuilt for this documentation update.

For the next test, use disposable isolated instances, not the tested instance:

1. Prepare a minimal Java 17 Forge 1.20.1 + Embeddium 0.3.31 baseline and a
   copied, pre-generated world with a fixed stationary viewpoint. Use Forge
   47.4.22 to match the existing provisioner's recorded metadata; verify its
   actual version. Keep hardware, JVM/heap, graphics driver, resolution, world,
   VSync/FPS cap, render/simulation distances, resource packs and shader state
   constant. The provisioner copies every baseline mod: manually verify the
   inventory contains only the intended baseline before provisioning.
2. Provision fresh CONTROL-A, CONTROL-B and TREATMENT directories with
   `python scripts/v2_benchmark.py provision --base <baseline> --world <world> --output <fresh-output> --production-jar build/libs/compilium-1.0.0.jar --recorder-jar neutral-benchmark-recorder/build/libs/neutral-benchmark-recorder-1.0.0.jar`.
   Check manifests and hashes; controls must have no Compilium, and treatment
   adds only the production JAR. All roles use the same neutral recorder JAR
   (SHA-256 `BC9A87C3A45E57E6E9CBDDF40346B011B1F2F39B88EE5944FD99FA92BC3B6C7C`).
3. First qualify the recorder in a disposable control: add JVM option
   `-Dneutral.benchmark.mode=stationary`, launch, enter the copied world at
   the saved viewpoint, and keep input still until output appears under
   `neutral-benchmark-results`. It begins automatically on world entry: 600
   client ticks settle, then 1,200 ticks measurement (approximately 30 and
   60 seconds at 20 ticks/s; wall time can vary). One result is written per
   process. Verify the result, motion evidence, startup mod list and clean exit;
   independently check the camera and scene. This recorder has not yet been
   validated in Minecraft, and its tick samples do not prove a fixed scene.
4. If qualified, restore identical world state for every run and collect
   randomized paired A/A trials first, ideally 16–20 accepted pairs using
   `python scripts/v2_benchmark.py order --pairs 18 --seed 1201201`. Retain
   individual logs and JSON, reject contaminated or moved runs using criteria
   set in advance, and determine the noise floor. Then use balanced paired
   control/treatment trials. Analyze P95/P99 frame time, slowest-1% FPS and
   average FPS with `scripts/v2_benchmark.py analyze`; retain raw captures and
   report variation and uncertainty. See `BENCHMARK_METHODOLOGY.md`.
5. For attribution, separately capture an in-world F3+L profile or JFR after
   warmup on the same fixed workload. Inspect render and integrated-server
   threads separately, including allocation and GC where available. Java
   samples do not measure GPU execution. Spark `/sparkc` is another option
   only if already available in an isolated environment; do not add it to the
   tested installation. A profile is diagnostic, not an A/B performance result.

The recorder may perturb measurements and its overhead is unquantified. Use a
separate recorder-overhead check and validate the scenario before treating
results as release evidence. This evidence review did not install mods or
automate the launcher.
