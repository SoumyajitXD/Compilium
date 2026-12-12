# dev.9 optimization audit: qualification limits

The current mixin inventory is authoritative for enabled hooks; older reports describing a build with no mixins are historical and do not describe dev.8/dev.9. All runtime evidence for this candidate remains outstanding, and names do not establish a measured benefit.

| Area | Implementation and assumption | Lifecycle / compatibility risks | Evidence |
|---|---|---|---|
| Font widths | `FontWidthMixin`, `FontWidthCache`, `StringSplitterMixin`; immutable bounded string keys and font-specific instances | Resource/font reload invalidates caches; render-thread ownership; custom fonts and concurrent reload require manual checks. Atomic pending invalidation prevents a concurrent notification being lost while clearing. | Unit checks; production mapping and in-game font behavior remain separate gates. |
| Particle providers | `ParticleProviderCacheMixin`, `ParticleProviderOptimizer`; type-to-provider caching | Registration invalidation, missing-provider cache and world changes; production accessors require exact mapping. | Unit checks, no in-game proof. |
| Empty particle buckets | `ParticleEngineRenderMixin`, `ParticleRenderOptimizer`; only selected vanilla render types and empty collections are skipped | Render setup and shader pipeline interactions require Oculus visual checks; modded render types pass through. | Unit checks; prior profiling did not establish a benefit. |
| Entity frustum | `EntityRendererCullingMixin`, `FrustumAccessor`; uses vanilla frustum and finite bounds | Forge/modded entity and shader passes require visual checks; disabled when EntityCulling is detected. | Unit checks; production and runtime unqualified. |
| Entity/block entity distance, names and shadows | mixins and optimizer classes with matching names | User-visible or context-dependent effects; custom renderers and shader passes need explicit safeguards and manual checks. | Unit checks, no current controlled A/B evidence. |
| Texture animation | `TextureAtlasAnimationMixin`, `TextureAnimationThrottler`; explicitly authorized adaptive action | State reset and shader transition safety; Oculus enabled/unknown is conservatively gated. | Decision tests; shader transitions unqualified in game. |
| Particle lighting and renderer lookup caches | Retired from dev.8 according to `MANUAL_RUNTIME_QUALIFICATION_DEV8.md`; no new hook is claimed. | Historical candidates lacked sufficient correctness/performance evidence. | No current optimization or performance claim. |

Defaults, feature gates and exact implementation must be checked against current `CompiliumConfig`, mixin plugin and compatibility matrix. The table is not a complete per-feature lifecycle or compatibility certification. More profiling is required before adding new hooks; no synthetic benchmark establishes Minecraft FPS improvement.
