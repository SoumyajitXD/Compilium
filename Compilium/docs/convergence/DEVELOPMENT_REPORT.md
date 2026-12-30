# Development Report — Compilium V1.1.0-dev.2 (Operation Convergence II)

**DEV.2 PARTIALLY INTEGRATED — SPECIFIC RUNTIME & COVERAGE ITEMS REMAIN**

## Result

Compilium V1.1.0-dev.2 resolves the primary upstream source-alignment blocker (recovering native Minecraft 1.20.1 Forge **FerriteCore 6.0.1**), migrates the primary compilation baseline to **Forge 47.4.32**, nearly triples upstream mixin coverage (**13 → 36** registered upstream mixin declarations across FerriteCore, ImmediatelyFast, and ModernFix), preserves **76/76 CAIE classes byte-identical** to Dev.1, passes **439/439 integrated JUnit tests** (including FerriteCore 6.0.1's native `FastMapTest` 9/9), and achieves **two byte-identical clean reproducible builds** on Forge 47.4.32.

## Paths & Identity

- **Dev.1 baseline preserved**: `C:\MinecraftJavaMods\Compilium\development\V1.1.0-dev.1\engineering-build-5.jar` (`4a9d27a5e39ae901d1b95d08d8983bb1152ee8fb3d1b6ca82935fc14d818b282`)
- **Recovered FerriteCore 6.0.1**: `C:\MinecraftJavaMods\Compilium\CompiliumForge1.20.1\ToBeMerged\FerriteCore-6.0.1-Forge-Reference` (`e123616aefd912a8ab8a59493d1f9248db79f8dc`)
- **Dev.2 workspace**: `C:\MinecraftJavaMods\Compilium\development\V1.1.0-dev.2\source`
- **Dev.2 candidate JAR**: `C:\MinecraftJavaMods\Compilium\development\V1.1.0-dev.2\compilium-1.1.0-dev.2.jar` (`15c77f53aa33f1202f1623dc5b67a6b79324a98f7d0e8ebce1e245d1766518eb`)

## Integration Summary

| Component | Dev.1 Mixins | Dev.2 Mixins | Key Dev.2 Additions |
|---|---:|---:|---|
| Compilium | 22 | 22 | Client reload listener wired to `Deduplicator.clearCaches()` |
| FerriteCore 6.0.1 (MIT) | 3 | **10** | Native `fastmap` + `googleaccess`/`googleimpl` (`FastMapEntryImmutableMap`), `predicates` (`And`/`Or`/`KeyValueCondition`), `dedupbakedquad`, `dedupmultipart` (`MixinMultipartBuilder`) |
| ImmediatelyFast 1.20.x (LGPL-3.0-or-later) | 2 | **5** | `FastTextDrawerMixin` + `FontSetAccessor` (`SodiumBufferBuilder`-safe), `FontAtlasResizeMixin` + `FontAtlasPolicy` (256→2048) |
| ModernFix 5.28 (LGPL-3.0-or-later) | 8 | **21** | Groups A–E: `fast_registry_validation`, `fast_forge_dummies`, `remove_biome_temperature_cache`, 4 `model_optimizations`, `deduplicate_wall_shapes`, `compact_bit_storage`, `compact_entity_models`, `cache_blockstate_cache_arrays`, `fix_loop_spin_waiting`, `model_data_manager_cme` |
| **Total upstream** | **13** | **36** | All gated via `UpstreamFeaturePolicy` & `UpstreamMixinPlugin` |

## Validation Summary

- **Forge 47.4.32**: Resolved, patched, decompiled, Parchment-applied, recompiled, and tested end-to-end. Root standalone also resolved and compiled against `forge-1.20.1-47.4.32_mapped_official_1.20.1.jar`.
- **Integrated JUnit (`genesis-renderer`)**: **66 suites, 439/439 passed** (0 failures, 0 errors, 0 skipped).
- **Python regression suites**: **26/26 passed** (6 root + 20 nested).
- **CAIE byte identity**: **76/76 classes identical** to Dev.1.
- **Reproducibility**: `build-1.jar` == `build-2.jar` (`15c77f53aa33f1202f1623dc5b67a6b79324a98f7d0e8ebce1e245d1766518eb`).

## Remaining Qualification Items

1. **Runtime client & dedicated-server testing pending**: No Minecraft client or dedicated server was launched. All Mixin application, `fastmap` `privateLookupIn` classloader behavior under ModLauncher, resource reloads, Oculus/EMF/ETF/EnhancedVisuals interactions, and Forge handshake tests require manual runtime execution.
2. **Intentionally deferred / excluded upstream groups**:
   - FerriteCore: `MixinMultipartModel` (`getQuads` conflicts with Embeddium's `StampedLock` `@Overwrite`), full `blockstatecache` shape-internal mutation, `threaddetec` (upstream instability).
   - ImmediatelyFast: Universal batching / `hud_batching` / `screen_batching` (conflicts with Embeddium `BufferSourceMixin` & Oculus `ExtendingBufferBuilder`), `sign_text_buffering` (Oculus RenderTarget risk), `disable_error_checking` (masks GL errors).
   - ModernFix: Remaining optional/experimental groups out of 223 upstream mixin files (e.g., `dynamic_resources` off by default, `chunk_meshing` superseded by Embeddium, `remove_chat_signing` off by default).
3. **Root `:compileHistoricalDev10`**: Requires a `.git` repository (not present in the copied `source/` snapshot) to extract historical commit `a618453`.
4. **Offline comparative microbenchmarks against standalone upstream combinations** and **live Forge 47.4.32 startup/MSPT/FPS** remain unmeasured (cannot be fabricated offline).
