# Compilium V1.0.0-dev.7 Manual Runtime Qualification Guide

**Important:** This guide is for manual in-game testing by the developer. Runtime qualification and in-game FPS measurements have NOT been executed in this offline development session.

## 1. Prerequisites & Artifacts

- Minecraft: `1.20.1`
- Forge: `47.4.29`
- Java: `17`
- Mandatory dependency: `embeddium-0.3.31+mc1.20.1.jar`
- Required compatibility test stack:
  - `oculus-mc1.20.1-1.8.0.jar`
  - `modernfix` (1.20.1)
  - `ferritecore` (1.20.1)
  - `ImmediatelyFast` (1.20.1)
- Compilium artifact: `<workspace-root>\Compilium-git-integration\dist\compilium-1.0.0-dev.7.jar`
- Neutral recorder artifact: `neutral-benchmark-recorder` JAR (kept identical across control and treatment lanes)
- Config file: `<instance>/config/compilium-client.toml`

## 2. Recommended Manual Test Sequence (9 Stages)

Execute in order using a **disposable test world** (never a production save), fixed resolution, VSync OFF, unlimited FPS cap (for adaptive tests), and identical JVM flags:

1. **Stage 1 — Baseline Control**: Forge 47.4.29 + Embeddium 0.3.31 + Neutral Recorder (no Compilium). Record baseline frame intervals.
2. **Stage 2 — Dev.6 Reference (Experimental Off)**: Forge + Embeddium + `compilium-1.0.0-dev.6.jar` with all `optimization.*` and `adaptive.*` toggles `false`. Verify startup, world entry, and zero log errors.
3. **Stage 3 — Dev.7 Baseline (Experimental Off)**: Forge + Embeddium + `compilium-1.0.0-dev.7.jar` with all toggles `false`. Verify clean bootstrap, `CompiliumMixinPlugin` log line, and `Compilium Intelligence Dashboard` opens via Mod Config screen.
4. **Stage 4 — Dev.7 Core Optimizations Individually (Ablation)**:
   Enable one `optimization.*` flag at a time, restart/reload as needed, and verify visual equivalence + frame-time stability:
   1. `optimization.skipEmptyParticleBuckets = true`
   2. `optimization.particleProviderCache = true`
   3. `optimization.entityRendererCache = true`
   4. `optimization.entityCullingNoAlloc = true`
   5. `optimization.entityLightProbeNoAlloc = true`
   6. `optimization.entityShadowPosNoAlloc = true`
   7. `optimization.blockEntityRendererCache = true`
   8. `optimization.blockEntityDistanceNoAlloc = true`
   9. `optimization.fontWidthCache = true`
   10. `optimization.stringSplitterWidthNoAlloc = true`
   11. `optimization.particleLightPositionCache = true` (experimental; test last)
5. **Stage 5 — Combined Quality-Preserving Configuration**:
   Enable the verified `optimization.*` flags together (`particleLightPositionCache` optional). Verify no visual artifacts, no missing entities/block entities/particles, and valid Unicode/formatting text widths (including toggling *Force Unicode Font* in Language settings).
6. **Stage 6 — Individual Adaptive Controllers**:
   Enable `general.developmentDiagnostics = true`, `general.overlay = true`, `adaptive.enabled = true`, `general.profile = "BALANCED"`, and authorize **one** `adaptive.allow*` permission per trial:
   1. `adaptive.allowAmbientParticles = true`
   2. `adaptive.allowEntityDistance = true`
   3. `adaptive.allowCloudDistance = true`
   4. `adaptive.allowSectionDistance = true` (experimental; inspect terrain edges/chunks carefully!)
   5. `adaptive.allowEntityShadows = true`
   6. `adaptive.allowBlockEntityDistance = true`
   7. `adaptive.allowTextureAnimations = true`
   8. `adaptive.allowAmbientTicks = true`
7. **Stage 7 — Full Authorized Adaptive Configuration**:
   Enable `adaptive.persistLearning = true` and multiple compatible adaptive permissions under `BALANCED` or `PERFORMANCE` profile. Verify multi-action stacking in the Diagnostics page, quality restoration when moving from heavy scenes to light scenes, and `compilium-learning.dat` persistence across restarts.
8. **Stage 8 — Oculus (Shaders Disabled & Enabled)**:
   Add `oculus-mc1.20.1-1.8.0.jar`.
   - With shaders **OFF**: verify `Compatibility` page shows `Oculus: SHADERS_DISABLED` and authorized actions work.
   - With shaders **ON** (select a shaderpack): verify `Compatibility` page shows `Oculus: SHADERS_ENABLED`, and that `entity_shadows_off`, `cloud_distance_*`, `section_distance_*`, and `block_entity_distance_*` are automatically restricted and rolled back!
   - Toggle shaders OFF -> ON -> OFF and verify clean transitions.
9. **Stage 9 — Full Required Optimization Stack**:
   Forge + Embeddium + Oculus + ModernFix + FerriteCore + ImmediatelyFast + Compilium dev.7. Verify startup, mixin compatibility, world entry, resource reload (`F3+T`), dimension change (Nether/End), and clean shutdown.

## 3. Visual Correctness, Restoration & World-Transition Checks

- **Entity & Block-Entity Culling**: Stand near chests, signs, banners, item frames, glowing squids, and mobs at frustum edges; rotate camera slowly and quickly to confirm no premature pop-in or missing renderers.
- **Text & Unicode**: Open chat, F3 debug screen, tooltips, and toggle *Force Unicode Font* to verify `FontWidthCache` invalidates on `FontManager.setRenames` and `StringSplitter` widths match vanilla.
- **Settings Restoration**:
  - Change `Entity Distance` manually in Video Settings while `entity_distance_*` is active -> confirm Compilium yields and does NOT overwrite your manual setting on rollback.
  - Quit to title / close game while adaptive actions are active -> inspect `options.txt` to confirm `entityDistanceScaling` and `entityShadows` were NOT permanently altered.
- **World Transitions**: Travel Overworld -> Nether -> Overworld and disconnect/reconnect; verify warmup resets, active actions roll back on world change, and no stale state leaks.

## 4. Performance Recorder & Diagnostic Collection

- Use `scripts/run_benchmarks.py` and `scripts/v2_benchmark.py` (never launch from automated tools without operator oversight) to collect `neutral-benchmark-recorder` JSON files and validate Phase C telemetry.
- Inspect the **Diagnostics** category in Compilium's config screen (or the in-game overlay) to record:
  - Mean / P95 / P99 frame time,
  - Workload classification & regime,
  - Selected forecast model & confidence,
  - Active adaptive actions, valid/rejected observation counts, last decision & rollback reason,
  - CAIE overhead (`us/tick`) and avoided-allocation counters.
- Collect `logs/latest.log` and any JFR recordings (`--jfrProfile`) from `run/debug/`.

## 5. Recovery Instructions

- To immediately disable all optimizations and adaptive controllers without removing the JAR:
  Delete `<instance>/config/compilium-client.toml` (or set all `optimization.*` and `adaptive.enabled` to `false`) and delete `<instance>/config/compilium-learning.dat`.
- Inside the game, open **Compilium Intelligence Dashboard** -> **Advanced Settings** -> **Restore setting defaults** / **Reset learned data**.
