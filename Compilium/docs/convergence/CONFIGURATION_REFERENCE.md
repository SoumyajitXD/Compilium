# Configuration Reference — Compilium V1.1.0-dev.2

All source-integrated upstream optimization toggles live in `config/compilium-upstream.properties` (restart required). Existing `config/compilium-client.toml` settings, CAIE profiles, and legacy preservation remain unchanged.

| Key | Default | Side | Component / Purpose |
|---|---|---|---|
| `immediatelyfast` | `true` | Client | Master toggle for ImmediatelyFast-derived modules |
| `immediatelyfast.fast_font_lookup` | `true` | Client | Render-thread resolved font lookup cache |
| `immediatelyfast.fast_buffer_upload` | `true` | Client | Dynamic VBO/IBO upload capacity reuse (Apple GPU guard + Oculus/Iris veto) |
| `immediatelyfast.fast_text_drawer` | `true` | Client | `Font.StringRenderOutput` last-buffer/font cache (`SodiumBufferBuilder`-safe) |
| `immediatelyfast.font_atlas_resizing` | `true` | Client | `FontTexture` glyph atlas resize (256→2048) |
| `ferritecore` | `true` | Common | Master toggle for FerriteCore 6.0.1 modules |
| `ferritecore.blockstatecache` | `true` | Common | Bounded `faceSturdy` boolean array deduplication |
| `ferritecore.fastmap` | `true` | Common | Native 6.0.1 `FastMap` neighbor lookup & state transition engine |
| `ferritecore.replace_property_map` | `true` | Common | Guava `ImmutableMap` view (`FastMapEntryImmutableMap`) — requires `fastmap` |
| `ferritecore.compact_fastmap` | `false` | Common / exp. | Dense mixed-radix `CompactFastMapKey` — requires `fastmap` |
| `ferritecore.populate_neighbor_table` | `false` | Common / exp. | Populate lazy `FastmapNeighborTable` instead of `CrashNeighborTable` — requires `fastmap` |
| `ferritecore.mrl` | `true` | Client | Normalized `ModelResourceLocation` variant string deduplication |
| `ferritecore.modelsides` | `false` | Client / exp. | Opt-in compact baked-model side lists |
| `ferritecore.predicates` | `true` | Client | Hash-sorted multipart predicate deduplication |
| `ferritecore.dedupbakedquad` | `true` | Client | `BakedQuad.vertices` `int[]` deduplication (reload-cleared) |
| `ferritecore.dedupmultipart` | `true` | Client | `MultiPartBakedModel.Builder` deduplication (Embeddium-safe, no `getQuads` redirect) |
| `modernfix` | `true` | Common | Master toggle for ModernFix 5.28 modules |
| `modernfix.tag_id_caching` | `true` | Common | Cache immutable tag location and string |
| `modernfix.forge_registry_lambda` | `true` | Common | Reduce `RegistryObject.get()` allocation |
| `modernfix.mojang_registry_size` | `true` | Common | Geometric backing storage growth |
| `modernfix.registry_ops_cme` | `true` | Common | Concurrent registry lookup memoization |
| `modernfix.fast_registry_validation` | `true` | Common | Cache `BitSet.nextClearBit` during `ForgeRegistry.add` |
| `modernfix.fast_forge_dummies` | `true` | Common | Stream-free `NamespacedWrapper.freeze()` dummy check |
| `modernfix.remove_biome_temperature_cache` | `true` | Common | Remove ineffective `Biome.getTemperature` cache |
| `modernfix.deduplicate_wall_shapes` | `true` | Common | Share identical `WallBlock` `VoxelShape` maps |
| `modernfix.compact_bit_storage` | `true` | Common | Compact oversized all-zero `PalettedContainer` read buffers |
| `modernfix.cache_blockstate_cache_arrays` | `true` | Common | Reuse `SupportType.values()` and `Direction.Axis.values()` in `Cache.<init>` |
| `modernfix.fix_loop_spin_waiting` | `true` | Common | `LockSupport.parkNanos` idle wait in `MinecraftServer` |
| `modernfix.cache_profile_texture_url` | `true` | Client | Bounded skin texture hash cache |
| `modernfix.model_optimizations` | `true` | Client | `MultiVariant`, `BooleanProperty`, `Property`, `Selector`, `Transformation` optimizations |
| `modernfix.compact_entity_models` | `true` | Client | Deduplicate identical `CubeDefinition.bake()` cubes |
| `modernfix.model_data_manager_cme` | `true` | Client | Concurrent `ModelDataManager` refresh set + main-thread refresh guard |

Standalone mods (`immediatelyfast`, `ferritecore`, `modernfix`) automatically disable their corresponding integrated module before transformation. Client-only keys are unconditionally disabled on dedicated servers.
