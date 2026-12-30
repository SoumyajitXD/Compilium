# Forge 47.4.32 Baseline Migration Report

## Summary

Per the Operation Convergence II mid-run amendment, Compilium V1.1.0-dev.2 migrated its primary Forge development and compilation baseline from **47.4.29** (root) / **47.3.0** (`genesis-renderer`) to **47.4.32** (`net.minecraftforge:forge:1.20.1-47.4.32`), while preserving backward compatibility metadata (`loaderVersion="[47,)"`, `versionRange="[47,)"`) for Forge 1.20.1.

## Provenance

- **Previous baseline**: Root `gradle.properties` = `47.4.29`; `genesis-renderer/gradle.properties` = `47.3.0`.
- **Updated baseline**: `net.minecraftforge:forge:1.20.1-47.4.32` (Minecraft `1.20.1`, Java `17`).
- **Official Maven endpoint**: `https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.32/forge-1.20.1-47.4.32.pom` (HTTP 200 verified).
- **Official Forge index**: `https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html`.
- **Parchment mappings**: Unchanged (`2023.09.03-1.20.1`).
- **Gradle / ModDevGradle / Java**: Unchanged (Gradle 8.10, `net.neoforged.moddev.legacyforge` 2.0.63-beta, JDK 17.0.17).

## Changed Build & Metadata Files

| File | Change |
|---|---|
| `gradle.properties` | `forge_version=47.4.29` → `47.4.32`, `mod_version=1.1.0-dev.1` → `1.1.0-dev.2` |
| `genesis-renderer/gradle.properties` | `forge_version=47.3.0` → `47.4.32` |
| `genesis-renderer/build.gradle.kts` | `version = "1.1.0-dev.1"` → `"1.1.0-dev.2"`; added `googleaccess`/`googleimpl` sourceSets and `.class_manual` packaging for FerriteCore 6.0.1 `fastmap` |
| `genesis-renderer/src/main/resources/META-INF/mods.toml` | `version="1.1.0-dev.1"` → `"1.1.0-dev.2"`; retained `loaderVersion="[47,)"` and `versionRange="[47,)"` |

## API, Mixin, and Transformation Findings

- `:createMinecraftArtifacts` resolved, patched (DiffPatch + NeoForge patches + JST + Parchment), and recompiled all 5,453 Minecraft/Forge 47.4.32 source files cleanly in 84.92s.
- All Compilium, Embeddium-derived, ImmediatelyFast-derived, FerriteCore 6.0.1, and ModernFix 5.28 mixins compiled cleanly against Forge 47.4.32 and generated `embeddium-refmap.json` with zero Mixin AP errors.
- Two minor source adaptations were required during Dev.2 integration (unrelated to 47.4.29→47.4.32 API breaks):
  - `AbstractBlockStateCacheMixin`: changed `@Mixin(BlockBehaviour.BlockStateBase.Cache.class)` to `@Mixin(targets = ...)` for the package-private inner class.
  - `ModelDataManagerMixin`: added `remap = false` on Forge `@Shadow` declarations (`refreshAt`, `needModelDataRefresh`).
  - `FontSetAccessor`: added `@Invoker("getFontSet")` mixin interface to access package-private `Font#getFontSet(ResourceLocation)` from `FastTextDrawerMixin` without modifying access transformers.
- No breaking Forge API changes between 47.4.29 and 47.4.32 were encountered across Compilium, CAIE, Embeddium, or the three integrated upstream modules.

## Regression & Validation Status (Forge 47.4.32)

- Integrated JUnit suite (`genesis-renderer`): **66 suites, 439/439 tests passed** (0 failures, 0 errors, 0 skipped), including FerriteCore 6.0.1's native `FastMapTest` (9/9) and `ImmediatelyFastFontAtlasTest` (3/3).
- Python regression suites: **26/26 passed** (6 root + 20 nested).
- Clean reproducible builds (`clean test reobfJar`) and JAR/CAIE/side-isolation verification are recorded in `PACKAGING_VALIDATION.md`.

## Backward Compatibility Assessment

- `META-INF/mods.toml` retains `loaderVersion="[47,)"`, `forge` `versionRange="[47,)"`, and `minecraft` `versionRange="[1.20.1,1.21)"`.
- No Forge 47.4.32-exclusive APIs were introduced; compatibility with Forge 47.4.29 is preserved in metadata and bytecode contracts.
- Note: Dev.1 regression results were gathered against Forge 47.3.0 / 47.4.29 and are explicitly distinguished from Dev.2's Forge 47.4.32 results.

## Remaining Runtime Validation

No Minecraft client or dedicated server was launched. Live Forge 47.4.32 mod loading, Mixin application order, dedicated-server startup, multiplayer handshake, and manual gameplay checks remain pending (`MANUAL_CLIENT_TEST_PLAN.md` and `MANUAL_SERVER_TEST_PLAN.md`).
