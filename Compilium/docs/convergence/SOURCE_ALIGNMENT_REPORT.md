# Source Alignment Report — Compilium V1.1.0-dev.2

## Upstream Source Alignment Summary

| Project | Previous Local Snapshot | Aligned Dev.2 Source | Full Git SHA / Version | License | Target Compatibility |
|---|---|---|---|---|---|
| **FerriteCore** | `ToBeMerged/FerriteCore-1.20.0` (6.1.1, MC 1.20.5, NeoForge 20.5, Java 21 — **incompatible**) | `ToBeMerged/FerriteCore-6.0.1-Forge-Reference` (preserved old snapshot untouched) | `e123616aefd912a8ab8a59493d1f9248db79f8dc` (Release 6.0.1, 2023-10-22) | MIT | MC **1.20.1**, Forge 47.1.3+, Java 17 (native Guava `ImmutableMap` support via `googleaccess`/`googleimpl`) |
| **ImmediatelyFast** | `ToBeMerged/ImmediatelyFast-1.20` (1.5.7-SNAPSHOT+1.20.4) | Verified multi-version compatible in place | Branch `1.20`, `1.5.7-SNAPSHOT+1.20.4` | LGPL-3.0-or-later | `supported_minecraft_versions=1.20,1.20.1,1.20.2,1.20.3,1.20.4`, `mods.toml` `[1.20,1.20.4]`, Java 17 |
| **ModernFix** | `ToBeMerged/ModernFix-1.20` (5.28 line) | Verified native MC 1.20.1 Forge in place | `release_line.txt`: `5.28` (`minecraft_version=1.20.1`, `enabled_platforms=forge`, `forge_version=1.20.1-47.4.0`) | LGPL-3.0-or-later | MC **1.20.1**, Forge 47.x, Java 17 |

## Recovery Method

- **FerriteCore 6.0.1**: Cloned directly from `https://github.com/malte0811/FerriteCore.git` with `--filter=blob:none --no-checkout` and checked out commit `e123616` (`e123616aefd912a8ab8a59493d1f9248db79f8dc`). The previously downloaded `FerriteCore-1.20.0` directory was preserved unmodified.
- **ImmediatelyFast 1.20.x**: Inspected `gradle.properties`, `forge/build.gradle`, `forge/src/main/resources/META-INF/mods.toml`, `mappings/yarnpatch.tiny`, and `common/` mixin plugins. Confirmed multi-version compatibility across `1.20–1.20.4` is achieved via stable target signatures, Intermediary/SRG stability, and Architectury Loom (no runtime MC version branching or version-split source sets).
- **ModernFix 5.28**: Inspected `gradle.properties`, `release_line.txt`, `build.gradle.kts`, and `src/main/java/org/embeddedt/modernfix/common/mixin/` (223 mixin files across `perf`, `bugfix`, `feature`, `core`, `safety`, `devenv`). Confirmed native MC 1.20.1 Forge target.

## Key Engineering Unlocks from Source Alignment

1. **FerriteCore `fastmap` + `googleaccess`/`googleimpl` unlocked**: Native Forge 1.20.1 FerriteCore 6.0.1 provides `FastMap`, `BinaryFastMapKey`, `CompactFastMapKey`, `FastmapNeighborTable`, `CrashNeighborTable`, `StateHolderImpl`, and Guava `ImmutableMap` subclassing (`FerriteCoreImmutableMapAccess` / `FastMapEntryImmutableMap` via `MethodHandles.privateLookupIn`). All 9/9 native upstream `FastMapTest` tests pass in Dev.2.
2. **ImmediatelyFast `FastTextDrawerMixin` and `FontAtlasResizeMixin` unlocked**: Verified safe alongside Embeddium with `FontSetAccessor` (`@Invoker`) and `SodiumBufferBuilder` safety fallback.
3. **ModernFix 5.28 expanded from 8 to 21 mixins**: Added 13 clean, zero-conflict Forge 1.20.1 mixins spanning Startup (Group A), Resources & Models (Group B), Memory (Group C), World & Server (Group D), and Bugfixes (Group E).
4. **Embeddium conflict prevented proactively**: FerriteCore's `MixinMultipartModel` (`@Redirect Map.get`/`Map.put` in `MultiPartBakedModel.getQuads`) would conflict with Embeddium's `MultipartBakedModelMixin` (`@Overwrite getQuads` with `StampedLock`). Only `MixinMultipartBuilder` was integrated.
