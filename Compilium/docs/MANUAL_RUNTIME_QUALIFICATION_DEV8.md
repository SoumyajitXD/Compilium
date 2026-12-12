# Compilium V1.0.0-dev.8 Manual Runtime Qualification Guide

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
- Compilium artifact: `<workspace-root>\Compilium-git-integration\dist\compilium-1.0.0-dev.8.jar`
- Neutral recorder artifact: `neutral-benchmark-recorder` JAR (kept identical across control and treatment lanes)
- Config file: `<instance>/config/compilium-client.toml`
- Diagnostic export directory: `<instance>/compilium-diagnostics/compilium-diagnostics-*.json`

Use `python scripts/prepare_manual_qualification.py --output <isolated_dir>` to generate isolated `compilium-client.toml` presets without modifying personal settings or worlds.

## 2. Prioritized Manual Testing Sequence

Execute in order using a **disposable test world**, fixed resolution, VSync OFF, unlimited FPS cap (for adaptive tests), and identical JVM flags:

### Phase 1 — Startup, Baseline & Disabled-Feature Verification (Run First)
1. **Stage 1 — Baseline Control**: Forge 47.4.29 + Embeddium 0.3.31 + Neutral Recorder (no Compilium).
2. **Stage 2 — Dev.8 All-Disabled Baseline**: Add `compilium-1.0.0-dev.8.jar` with all `optimization.*` and `adaptive.enabled` set to `false` (`01_baseline_disabled.toml`). Verify clean startup, `CompiliumMixinPlugin` log line, zero mixin errors, and that `Compilium Intelligence Dashboard` opens with all 8 categories and `Export diagnostics JSON` works.
3. **Stage 3 — Dev.8 Conservative Profile**: Enable `general.developmentDiagnostics = true`, `general.profile = "CONSERVATIVE"`, `adaptive.enabled = true` (`02_dev8_conservative.toml`). Verify zero quality reductions occur.

### Phase 2 — Individual Core Optimizations (Ablation)
Enable one `optimization.*` flag at a time and verify visual equivalence and frame-time stability:
1. `optimization.skipEmptyParticleBuckets = true`
2. `optimization.particleProviderCache = true`
3. `optimization.entityCullingNoAlloc = true`
4. `optimization.blockEntityDistanceNoAlloc = true`
5. `optimization.fontWidthCache = true`
6. `optimization.stringSplitterWidthNoAlloc = true`
7. `optimization.stringSplitterExtendedNoAlloc = true` (New in dev.8)
8. `optimization.entityNameTagNoAlloc = true` (New in dev.8)

*Note: Dev.7's `particleLightPositionCache`, `entityRendererCache`, `entityLightProbeNoAlloc`, `entityShadowPosNoAlloc`, and `blockEntityRendererCache` were rejected and removed in dev.8.*

### Phase 3 — Combined Core Optimizations
Enable all 8 quality-preserving `optimization.*` flags together (`03_combined_core_optimizations.toml`). Verify no visual artifacts, no missing entities/block entities/particles, valid Unicode/formatting text widths (toggle *Force Unicode Font* in Language settings), and correct `"deadmau5"` / standard nametag rendering.

### Phase 4 — Individual Adaptive Controllers (CAIE 3.0)
Enable `general.developmentDiagnostics = true`, `general.overlay = true`, `adaptive.enabled = true`, `general.profile = "BALANCED"`, and authorize **one** `adaptive.allow*` permission per trial:
1. `adaptive.allowAmbientParticles = true`
2. `adaptive.allowEntityDistance = true` (verify `options.txt` `entityDistanceScaling` is NEVER altered!)
3. `adaptive.allowCloudDistance = true`
4. `adaptive.allowEntityShadows = true` (verify shadows turn off/on cleanly without self-canceling or leaking `shouldRenderShadow = false`)
5. `adaptive.allowBlockEntityDistance = true` (verify custom modded block entity renderers are preserved)
6. `adaptive.allowTextureAnimations = true` (verify all `TextureAtlas` instances animate at `1/interval`, no frozen atlases)
7. `adaptive.allowAmbientTicks = true` (verify works independently even with `allowAmbientParticles = false`)
8. `adaptive.allowSectionDistance = true` (experimental; inspect terrain edges/chunks carefully!)

### Phase 5 — Combined Authorized Adaptive + Full Compatibility Stack
1. **Combined Authorized (`04_combined_authorized.toml`)**: Enable `adaptive.persistLearning = true` and authorized non-experimental controllers under `BALANCED` or `PERFORMANCE`. Verify quality budget utilization (`q=used/max`), gradual recovery with hysteresis when moving from heavy scenes to light scenes, and `compilium-learning.dat` (schema v3) persistence across restarts.
2. **Oculus (Shaders OFF & ON)**:
   - Shaders OFF: verify `Compatibility` page shows `Oculus: SHADERS_DISABLED` and authorized actions work.
   - Shaders ON: verify `Compatibility` page shows `Oculus: SHADERS_ENABLED` and `entity_shadows`, `cloud_distance`, `section_distance`, and `block_entity_distance` are restricted and rolled back.
3. **Full Required Stack (`05_full_compatibility_stack.toml`)**: Forge + Embeddium + Oculus + ModernFix + FerriteCore + ImmediatelyFast + Compilium dev.8. Verify startup, world entry, resource reload (`F3+T`), dimension change (Nether/End), diagnostic JSON export, and clean shutdown.

## 3. Diagnostic Export Collection

Click **Export diagnostics JSON** in the **Diagnostics** category of the Compilium config screen to write `<instance>/compilium-diagnostics/compilium-diagnostics-<timestamp>.json`. Provide:
- `logs/latest.log`
- `neutral-benchmark-recorder` JSON frame-time recordings
- `<instance>/config/compilium-client.toml`
- `<instance>/compilium-diagnostics/compilium-diagnostics-*.json`
