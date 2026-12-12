# Compilium V1.0.0 Known Issues & Limitations

## Runtime & Qualification Scope

- **Final V1.0.0 binary pending final manual smoke test**: The `1.0.0` binary was qualified offline (Java 17 clean build, 511 JUnit tests, 30 Python tests, 17 OpenGL 3.3 fixtures, and static mixin/JAR checks). Minecraft was **not** launched during this release finalization. The `1.0.0-dev.21` baseline was manually runtime-tested with Oculus `1.8.0` and Zepholume Shaders `V1.1.0` (Ultra) on Forge `47.4.29`.
- **Unverified mod combinations**: While `ModCompatibility` and `FeatureCompatibilityRegistry` include support for ImmediatelyFast, ModernFix, FerriteCore, EntityCulling, and Entity Model Features by source design, only Forge `47.4.29` + Oculus `1.8.0` (+ `tl_skin_cape` in the developer's test instance) has been manually runtime-tested.

## Non-Blocking Warnings & External Behavior

- **`Id must be specified in OptionPage 'Shader Packs...'`**: Logged by Embeddium's `OptionPage` constructor when Oculus `1.8.0` registers its `'Shader Packs...'` page without an `OptionIdentifier`. Harmless external limitation in Oculus `1.8.0`.
- **First-run `compilium-client.toml` correction warnings**: On a fresh instance without `compilium-client.toml`, Forge/NightConfig logs `Incorrect key ... was corrected from null to its default` while populating the initial TOML file. Subsequent startups load cleanly.
- **Embeddium internal mixin taint notice**: Embeddium's `MixinTaintDetector` logs an `ERROR`-level taint message when Compilium and Oculus apply mixins to internal `me.jellysquid.mods.sodium.*` classes. This is expected for the integrated renderer + Oculus.

## Configuration & UI Limitations

- **No cross-store atomic Apply**: Simultaneous pending edits across Compilium (`CompiliumOptionStorage`) and Embeddium/Vanilla (`SodiumOptionsStorage`, `MinecraftOptionsStorage`) are rejected before saving so Compilium's atomic store is never partially committed alongside non-transactional stores. Apply each group separately or use **Undo**.
- **Third-party store `SAVE_FAILED` + `Undo` limitation**: For non-Compilium stores (`MinecraftOptionsStorage`, `SodiumOptionsStorage`), `OptionImpl.stageChanges()` mutates the live in-memory options object prior to `storage.save()`. If a third-party `storage.save()` fails, clicking `Undo` reads back the in-memory value rather than the pre-edit disk value.
- **GPU metrics in HUD**: `Display Metrics` -> `GPU` reports `GPU: N/A (unsupported)` because vendor-neutral OpenGL GPU utilization telemetry is not implemented.
- **Offline source-archive rebuild note**: Rebuilding from `source/compilium-1.0.0-source.zip` requires JDK 17 and cached Gradle/Forge/Minecraft/Fabric artifacts (root historical tests also require the `refs/compilium/historical/dev10` Git object `a618453a3fd18108781291fecc580e4ba89eb006`).
