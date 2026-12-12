# Optimization audit — dev.12

## Entity & Block Entity Visibility Controls
- **Entity visibility policy (`EntityDistanceOptimizer` + `EntityRenderDispatcherDistanceMixin`)**: Injects at `@At("RETURN")` on `EntityRenderDispatcher.shouldRender` (`m_114397_`), immediately returning when vanilla/renderer already returned `false` or when all scales are `>= 0.999` (`isDefaultNoOp()`). Supports global scale (`LevelRendererAdaptiveMixin`), separate hostile distance scale, per-category multipliers (`PASSIVE`, `AMBIENT`, `PROJECTILE`, `ITEM`, `MISC`), precompiled `Set<ResourceLocation>` and `Set<String>` exemptions, and conservative exemptions for players, bosses, multipart entities, vehicles/passengers, glowing/leashed entities, large/non-finite bounds, and custom `EntityRenderer.shouldRender` (`m_5523_`) overrides cached via `ClassValue`.
- **Block entity visibility (`BlockEntityDistanceOptimizer` + `BlockEntityRendererDistanceMixin`)**: Preserves all dev.11 correctness fixes (original decision honored, custom/interface `shouldRender` checks preserved, off-screen/large bounds exempt, shader suspension). Interactive list editing added via `CompiliumExemptionScreen`.

## Targeted JMH Microbenchmarks (Java 17, 3 forks, 5 warmups, 5 measurements, GC profiler)
Measured in `build/jmh-results-dev12.json` on Intel Core i3-12100 (Windows 11):
- `entityVisibilityPolicyEvaluate` (`enabled=true`): **1.925 +/- 0.044 ns/op**, `0.0000 B/op`
- `entityVisibilityPolicyEvaluate` (`enabled=false`): **1.199 +/- 0.023 ns/op**, `0.0000 B/op`
- `entityCategoryScaleLookup` (`enabled=true` / `false`): **1.198 +/- 0.052 ns/op** / **0.712 +/- 0.029 ns/op**, `0.0000 B/op`
- `entityRegistryExemptionLookup` (`enabled=true` / `false`): **5.405 +/- 0.092 ns/op** / **5.375 +/- 0.124 ns/op**, `0.0001 B/op`
- `blockEntityVisibilityControl` (`enabled=true` / `false`): **6.940 +/- 0.187 ns/op** / **0.717 +/- 0.044 ns/op**, `0.0001 / 0.0000 B/op`
- `compatibilityEligibleCheck`: **7.379 +/- 0.396 ns/op**, `0.0001 B/op`
- `compatibilityDisabledOverhead`: **3.802 +/- 0.058 ns/op**, `0.0000 B/op`
- `modCompatibilityShaderGate`: **4.165 +/- 0.090 ns/op**, `0.0000 B/op`
- `adaptiveControllerRevalidatePermissions`: **1.072 +/- 0.020 ns/op**, `0.0000 B/op`
- `adaptiveEngineObserveAndPredict`: **74.041 +/- 2.101 ns/op**, `0.0009 B/op`
- `arbiterAndControllerTick` (per 2s window): **460.939 +/- 24.757 ns/op**, `1400.0 B/op`

Microbenchmarks verify near-zero evaluation and disabled-state overhead; they are not claims of in-game Minecraft FPS gains.

## Leaves Optimization (Deferred to dev.13)
Inspected Embeddium 0.3.31 (`org.embeddedt.embeddium.api.BlockRendererRegistry` and `me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache`). `BlockRendererRegistry` targets custom block renderers rather than general leaf-face culling, while `BlockOcclusionCache.shouldDrawSide` sits in internal `me.jellysquid.mods.sodium.*` packages where direct mixin injection triggers Embeddium's taint detection and risks breaking modded leaves, custom models, resource packs, and shader shadow passes. Per milestone rules, leaves optimization is deferred to dev.13 and no placeholder setting was added.
