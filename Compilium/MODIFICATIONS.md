# Upstream Modifications — Compilium V1.0.0

This document records all modifications made to the upstream **Embeddium** (`dee0ebde6aea8b158613cd3b8ea5cdf0c1f6a9bf`, branch `20.1/forge`) source tree inside `genesis-renderer/`.

## Modified Upstream Java Files (12)

1. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/compatibility/checks/EarlyDriverScanner.java`
   - Rebrands unsupported-driver dialog title to `"Compilium Renderer - Unsupported Driver"`.
2. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/compatibility/checks/ModuleScanner.java`
   - Rebrands RTSS incompatibility dialog title to `"Compilium Renderer"`.
3. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/gui/options/OptionImpl.java`
   - Splits `applyChanges()` into `stageChanges()` and `commitStagedChanges()` to support Compilium's transactional settings apply/rollback.
4. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/gui/SodiumGameOptionPages.java`
   - Integrates `CompiliumVideoOptionsIntegration` for fullscreen mode selection, General HUD group, and Quality fog/clouds group.
5. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/gui/SodiumOptionsGUI.java`
   - Rebrands screen title to `"Compilium Video Settings"`, removes donation buttons, renders recovery-required warning banner via `CompiliumOptionStorage`, and tracks `hasCompiliumChanges`.
6. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/render/chunk/DefaultChunkRenderer.java`
   - Inserts `org.compilium.diagnostics.TextureDiagnostics.captureIfRequested()` hook before `multiDrawElementsBaseVertex`.
7. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/render/chunk/RenderSectionManager.java`
   - Invalidates chunk column snapshot cache (`this.sectionCache.invalidateColumn(x, z)`) on `onChunkAdded` and `onChunkRemoved`.
8. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/world/cloned/ClonedChunkSectionCache.java`
   - Adds `public synchronized void invalidateColumn(int x, int z)`.
9. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/mixin/core/MinecraftClientMixin.java`
   - Schedules `TextureDiagnostics::requestAfterReload` after resource reload completion.
10. `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/mixin/features/gui/hooks/debug/DebugHudMixin.java`
    - Delegates F3 debug HUD renderer/adaptive/shader presentation to `DebugInfoPresentation` and `ModList` `"compilium"` version lookup.
11. `genesis-renderer/src/main/java/org/embeddedt/embeddium/gui/EmbeddiumVideoOptionsScreen.java`
    - Uses `compilium:textures/gui/logo.png`, sets title `"Compilium Video Settings"`, removes donation/prompt timers, and groups `"compilium"` options under `"embeddium"` sidebar tab.
12. `genesis-renderer/src/main/java/org/embeddedt/embeddium/gui/frame/tab/TabHeaderWidget.java`
    - Maps `"embeddium"` tab label to `"Compilium"` and resolves its logo from modId `"compilium"`.

## Modified Upstream Resource Files (8)

- `genesis-renderer/src/main/resources/assets/embeddium/lang/{de_de,en_us,es_es,fr_fr,uk_ua,zh_cn}.json` — Updated conflicting-mod and tooltip strings to reference Compilium.
- `genesis-renderer/src/main/resources/assets/sodium/lang/en_us.json` — Updated `sodium.console.*` strings to reference Compilium.
- `genesis-renderer/src/main/resources/META-INF/mods.toml` — Declared `license="Apache-2.0 AND LGPL-3.0-only"`, added `compilium` mod metadata and dependencies, and updated `embeddium`/`rubidium` compatibility display names.

## Build System Modifications (`genesis-renderer/`)

- `genesis-renderer/build.gradle.kts` — Added `src/compilium/java` to `main` sourceSet, applied `compilium-tests.gradle`, included `compilium.mixins.json`, guarded `local_maven` publishing repo, and packaged `COMPILIUM-LICENSE` and `COMPILIUM-THIRD-PARTY-NOTICES.md` into the output JAR.
- `genesis-renderer/buildSrc/.../DownloadOfficialMappingsTask.java` & `RemapperPlugin.java` — Removed bundled mappings lookup; downloads official Mojang `client_mappings` into `build/` with SHA-1 and pinned SHA-256 verification.

## V1.0.3-dev.1 upstream modifications

- `genesis-renderer/src/main/java/org/embeddedt/embeddium/gui/EmbeddiumVideoOptionsScreen.java`: use the 80 × 80 runtime PNG derivative of the approved Compilium artwork. Preserve existing GUI bounds and resource identity.
- `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/mixin/SodiumMixinPlugin.java`: identify Compilium's integrated Embeddium renderer in the startup configuration diagnostic, preserving upstream compatibility logic.
- `genesis-renderer/src/main/resources/assets/compilium/textures/gui/logo.png`: replace obsolete Compilium artwork with the approved static derivative. Original approved JPEG remains included.
