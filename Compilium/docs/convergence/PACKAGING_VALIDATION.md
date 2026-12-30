# Packaging Validation — Compilium V1.1.0-dev.2

## Clean Reproducible Builds (Forge 47.4.32)

| Artifact | Size | SHA-256 |
|---|---:|---|
| `build-1.jar` | Verified | `15c77f53aa33f1202f1623dc5b67a6b79324a98f7d0e8ebce1e245d1766518eb` |
| `build-2.jar` | Verified | `15c77f53aa33f1202f1623dc5b67a6b79324a98f7d0e8ebce1e245d1766518eb` |
| `compilium-1.1.0-dev.2.jar` | Copy of `build-2.jar` | `15c77f53aa33f1202f1623dc5b67a6b79324a98f7d0e8ebce1e245d1766518eb` |

Both independent clean builds used JDK 17.0.17, Gradle 8.10, and `--offline --no-daemon --no-build-cache --max-workers=2 clean test reobfJar` against **`net.minecraftforge:forge:1.20.1-47.4.32`**. Byte-for-byte reproducibility: **PASS (`True`)**.

## Static JAR Audit Results

- **Archive integrity**: 1,329 entries, `bad_crc: None`, 0 exact duplicates, 0 case-insensitive duplicates.
- **Bytecode level**: 947 top-level `.class` files, **100% Java 17 (major 61)**.
- **FerriteCore 6.0.1 Guava bridges**: All 3 `.class_manual` files packaged under `googleaccess/com/google/common/collect/` (`FerriteCoreEntrySetAccess`, `FerriteCoreImmutableCollectionAccess`, `FerriteCoreImmutableMapAccess`). `malte0811/ferritecore/fastmap/immutable/FastMapEntryImmutableMap.class` present.
- **Mod metadata (`META-INF/mods.toml`)**: `modIds = ['compilium', 'embeddium', 'rubidium']`, `compilium` version `1.1.0-dev.2`, `loaderVersion="[47,)"`, `forge` `versionRange="[47,)"`, `minecraft` `versionRange="[1.20.1,1.21)"`. No fake `immediatelyfast`, `ferritecore`, or `modernfix` mod IDs.
- **Mixin configs (5 total, 0 missing classes)**:
  - `embeddium.mixins.json` (dynamic via `SodiumMixinPlugin`)
  - `compilium.mixins.json`: 22
  - `compilium.ferritecore.mixins.json`: 10 (up from 3 in Dev.1)
  - `compilium.immediatelyfast.mixins.json`: 5 (up from 2 in Dev.1)
  - `compilium.modernfix.mixins.json`: 21 (up from 8 in Dev.1)
- **CAIE preservation**: **76/76 CAIE classes byte-identical** to Dev.1 (`engineering-build-5.jar`), 0 diffs.
- **Licenses**: Apache-2.0, LGPL-3.0-only, LGPL-3.0-or-later (ImmediatelyFast & ModernFix), MIT (FerriteCore 6.0.1 & MixinExtras & RSO), and `COMPILIUM-THIRD-PARTY-NOTICES.md` preserved inside archive.
