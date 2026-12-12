# Compilium V1.0.0 Changelog

Initial stable release of **Compilium** for **Minecraft Forge 1.20.1** (Forge `[47,)`, Java `17`, client-side).

## Highlights

- **Integrated Embeddium-Derived Renderer**: Combined client-side rendering pipeline with `embeddium` (`0.3.31+mc1.20.1`) and `rubidium` (`0.7.1`) compatibility metadata so no separate Embeddium JAR is required.
- **Compilium Video Settings UI**: Unified Video Settings screen with search, Undo/Apply/Done transaction safety, and dedicated categories (`General`, `Quality`, `Performance`, `Advanced`, `True Darkness`, `Entity Culling`, `Graphics Extras`, `HUD & Debug`, `Adaptive Engine`, and `Shader Packs...` when Oculus is installed).
- **Quality-Preserving Opt-In Optimizations (`Advanced`)**: Eight allocation-reduction and caching optimizations (`Skip Empty Particle Buckets`, `Particle Provider Cache`, `Zero-Alloc Entity Culling`, `Zero-Alloc BE Distance`, `Font Width Cache`, `Zero-Alloc Text Width`, `Zero-Alloc Text Split`, `Zero-Alloc Nametag Check`), defaulting conservatively to `OFF`.
- **Entity & Block Entity Rendering Controls (`Entity Culling`)**: Optional horizontal/vertical distance caps, spherical block-entity distance cap, per-category entity distance scales, and interactive exemption lists.
- **Graphics Extras & True Darkness**: `F11` borderless fullscreen mode (`Off`, `Attach`, `Replace`), Fast Language Reload, configurable camera zoom (`C` key), XYZ coordinates, in-game clock, cloud height/distance cap, per-dimension fog controls, `True Darkness` ambient light floor (auto-disabled under active Oculus shaders), and granular particle controls.
- **Performance HUD & F3 Diagnostics (`HUD & Debug`)**: `Off`, `Minimal`, `Standard`, and `Advanced` HUD modes with configurable corner, scale, opacity, dynamic FPS coloring, frame-time graph, rolling window, `Hide on F3`, `Hide on F1`, and additive F3 section (`Compilium Renderer (1.0.0)`).
- **Adaptive Engine (CAIE, Opt-In)**: Disabled by default; local adaptive controller with `Conservative`, `Balanced` (default), `Performance`, `Aggressive`, and `Custom` profiles, FPS target, explicit per-action authorization locks, movement-aware context, and optional local learning persistence (no external or generative AI services).
- **Configuration Safety & Compatibility**: Atomic persist-before-publish storage (`config/compilium-settings.dat` with `.bak` recovery and legacy `compilium-client.toml` migration), mixed-store Apply protection, and automatic compatibility gating for Oculus, EntityCulling, Sodium Extras, and Chloride.

## Changes Included in Final `1.0.0` (`1.0.0-rc.2` Baseline)

- **Version Finalization**: Set `1.0.0` across `mods.toml`, Gradle configuration, and F3 renderer identification (`Compilium Renderer (1.0.0)`).
- **Minimal FPS & HUD Stabilization**: Fixed Minimal FPS readiness, recorder warm-up, extreme frame-rate handling, detailed text coloring, negative `System.nanoTime()` refresh scheduling, and skipped unnecessary rolling-window sorting/graph copying in `Minimal` mode; removed obsolete overlay headings and branding controls.
- **Configuration & Recovery Hardening**: Synchronized `general.profile` when adjusting `Target FPS`, preserved valid settings during legacy migration while repairing conflicts and retaining damaged bytes, protected uncertain persistence failures against further edits, and added `ROLLBACK_FAILED` -> `RECOVERY_BLOCKED` fault-injection test coverage.
- **Shader & Compatibility Gating**: Disabled `Block Entity Spherical Cap` under active Oculus shaders and reduced compatibility snapshot allocations while preserving per-render-tick Oculus shader state checks.
- **Licensing & Build Hygiene**: Updated `COMPILIUM-THIRD-PARTY-NOTICES.md` and `THIRD_PARTY_NOTICES.md`, added `LICENSES/` texts and `MODIFICATIONS.md`, and replaced bundled Mojang mappings in the source distribution with pinned SHA-256 build-time download (`DownloadOfficialMappingsTask`).
