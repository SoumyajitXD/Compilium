# Compilium 1.1.0 ("Operation Singularity")

Compilium is a universal client/server Minecraft **1.20.1** Forge (**47.4.32**) performance platform with an integrated Embeddium-derived client renderer, CAIE/CAML adaptive optimization engine, configurable core optimizations, diagnostics, and selected source adaptations from ImmediatelyFast, FerriteCore, and ModernFix. **Java 17** is required.

- **Target**: Minecraft `1.20.1` | Forge `47.4.32` | Java `17` (universal client/server)
- **CurseForge Release Type**: **Release**
- **Config note**: Runtime settings persisted in `config/compilium-settings.dat` override TOML defaults where applicable.
- **Artifact**: `genesis-renderer/build/libs/compilium-1.1.0.jar` (the root build is a standalone regression-verification build and must not be installed in a Minecraft instance).

## Validation Summary

Promoted code-frozen from `1.1.0-rc.3` to `1.1.0` (version metadata and documentation only; zero functional code diff).

Manual runtime testing on `compilium-1.1.0-rc.3.jar` (Minecraft `1.20.1`, Forge `47.4.32`, Java `17.0.15`, Intel UHD Graphics 730, OpenGL `4.6.0 - Build 32.0.101.7088`) passed cleanly on the tested paths:
- Isolated test (`compilium-1.1.0-rc.3.jar` + `oculus-mc1.20.1-1.8.0.jar`, `shaders=false`, 16 RD / 16 SD, Overworld village survival): 143–163 FPS (`AVG 130–167`, `P95 9.7–12.1 ms`, `P99 13.8–16.0 ms`, GL timer `5.0–6.6 ms`, `Core switches: 8/8`, `IF 3/4 | FC 7/10 | MF 20/20`), clean CAIE state transitions, `20.0 TPS` server ticks, clean save and exit, zero Compilium errors/exceptions.
- Full modpack test (Still Watching Next, 50+ mods including Still Watching Core `1.1.1-rc.1`, Oculus `1.8.0`, EMF/ETF, Xaero's, FancyMenu, JEI, TaCZ, `shaders=false`, 13.7-minute Overworld survival): zero Compilium errors/exceptions and clean exit.

**Unverified scope in supplied `rc.3` logs**: Overworld with `shaders=false` only (no Nether/End transition and no active shaderpack pass were recorded in those logs).

## Licensing

Original Compilium code is licensed under **Apache-2.0**. The integrated Embeddium/Sodium-derived renderer and upstream-derived components (ImmediatelyFast, FerriteCore, ModernFix) retain their original upstream licenses (`LGPL-3.0-only`, `LGPL-3.0-or-later`, `MIT`). See `LICENSE`, `NOTICE`, `THIRD_PARTY_NOTICES.md`, `LICENSE_MATRIX.md`, `UPSTREAM_PROVENANCE.md`, `UPSTREAM_MODIFICATIONS.md`, and `BUILD_INSTRUCTIONS.md`.
