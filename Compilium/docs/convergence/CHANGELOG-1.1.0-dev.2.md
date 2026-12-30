# Changelog — Compilium V1.1.0-dev.2

## Highlights

- **Forge 47.4.32 baseline migration**: Updated primary development and compilation baseline to `net.minecraftforge:forge:1.20.1-47.4.32` while preserving `[47,)` compatibility metadata.
- **FerriteCore 6.0.1 native source recovery & integration** (`e123616aefd912a8ab8a59493d1f9248db79f8dc`, MIT):
  - Integrated native `fastmap` (`FastMap`, `BinaryFastMapKey`, `CompactFastMapKey`, `PropertyIndexer`, `FastmapNeighborTable`, `CrashNeighborTable`, `StateHolderImpl`, `FastMapStateHolderMixin`).
  - Packaged `googleaccess` (`.class_manual`) and `googleimpl` (`FastMapEntryImmutableMap`) for Guava `ImmutableMap` ABI compatibility on Minecraft 1.20.1.
  - Integrated `predicates` (`AndConditionMixin`, `OrConditionMixin`, `KeyValueConditionMixin`), `dedupbakedquad` (`BakedQuadAccess`, `SimpleModelBuilderMixin`), and `dedupmultipart` (`MixinMultipartBuilder` only, preserving Embeddium's `StampedLock` `getQuads`).
  - Wired `Deduplicator.clearCaches()` into `CompiliumClientBootstrap`'s client resource reload listener.
  - Preserved Dev.1's `blockstatecache`, `mrl`, and opt-in `modelsides`.
- **ImmediatelyFast 1.20.x expansion** (`LGPL-3.0-or-later`):
  - Verified multi-version `1.20–1.20.4` compatibility metadata and architecture.
  - Added `FastTextDrawerMixin` (with `FontSetAccessor` `@Invoker` and `SodiumBufferBuilder` safety guard).
  - Added `FontAtlasResizeMixin` + `FontAtlasPolicy` (256→2048 glyph atlas resizing).
  - Preserved Dev.1's `FastFontLookupMixin` and `FastBufferUploadMixin`.
- **ModernFix 5.28 expansion** (`LGPL-3.0-or-later`):
  - Added 13 mixins across Groups A–E: `fast_registry_validation`, `fast_forge_dummies`, `remove_biome_temperature_cache`, remaining 4 `model_optimizations` mixins, `deduplicate_wall_shapes`, `compact_bit_storage`, `compact_entity_models`, `cache_blockstate_cache_arrays`, `fix_loop_spin_waiting`, and `model_data_manager_cme`.
  - Preserved all 8 Dev.1 ModernFix mixins.
- **Testing & Policy**:
  - Expanded `UpstreamFeaturePolicy`, `UpstreamMixinPlugin`, and `UpstreamFeaturePolicyTest`.
  - Added FerriteCore 6.0.1's native `FastMapTest` (9/9 passing) and `ImmediatelyFastFontAtlasTest` (3/3 passing).
  - Integrated JUnit suite increased from 426 to **439/439 passing** on Forge 47.4.32.
