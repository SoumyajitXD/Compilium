# Compilium V1.0.0 Installation Guide

## Requirements

- **Minecraft**: `1.20.1`
- **Mod Loader**: Minecraft Forge `1.20.1` (`47.x`, tested on `47.4.29`)
- **Java**: **Java 17** (tested on Java `17.0.15` and `17.0.17`)
- **Side**: Client-side only

## Dependencies & Renderer Architecture

Compilium V1.0.0 is distributed as a **single combined-renderer JAR** (`compilium-1.0.0.jar`) that integrates an Embeddium-derived renderer (`embeddium` `0.3.31+mc1.20.1` and `rubidium` `0.7.1` compatibility declarations) and bundles `MixinExtras` `0.3.5` via Jar-in-Jar.

- **Separate Embeddium / Rubidium**: **Remove any standalone Embeddium or Rubidium JAR** from your `mods/` folder. Compilium provides the renderer directly; installing a second Embeddium or Rubidium JAR will conflict.
- **Required external mods**: None.
- **Optional compatible mods**:
  - **Oculus** (`1.8.0` tested; `[1.8.0,2.0)`): Supported. Compilium automatically disables shader-incompatible features (such as True Darkness, global/per-dimension Fog, Compact Vertex Format, and Block Entity Spherical Cap) while shaders are active.
  - **EntityCulling**, **FerriteCore**, **ImmediatelyFast**, **ModernFix**, **Entity Model Features**: Supported by source design and compatibility gating (see `reports/compatibility-matrix.md` for runtime verification status).
- **Incompatible mods** (enforced in `mods.toml`):
  - `sodiumextras` / `chloride` / `textrues_embeddium_options`: Compilium provides native Video Settings and Graphics Extras parity; do not install alongside Compilium.

## Installation Steps

1. Ensure Forge `1.20.1` (`47.4.29` or compatible `47.x`) and Java `17` are configured for your profile.
2. Back up your `config/` folder (`compilium-settings.dat`, `compilium-client.toml`, `embeddium-options.json`, and `options.txt`).
3. Remove any standalone Embeddium or Rubidium JARs from `.minecraft/mods/`.
4. Copy `compilium-1.0.0.jar` into `.minecraft/mods/`.
5. Verify the file checksum against `SHA256SUMS.txt` if desired.

## Upgrading from `1.0.0-dev.21`

- Replace `compilium-1.0.0-dev.21.jar` in `mods/` with `compilium-1.0.0.jar`.
- Existing settings in `config/compilium-settings.dat` are preserved automatically.

## Recommended First-Run Settings

- Leave **Performance Profile** on **Balanced** (`60 FPS` adaptive target) and **Adaptive Controller** **Off** for baseline stability.
- Keep the 8 low-level toggles under **Advanced** (`Skip Empty Particle Buckets`, `Particle Provider Cache`, `Zero-Alloc *`, `Font Width Cache`) at their default **Off** state unless you specifically test them in your modpack.
- Use **Display FPS** -> **Minimal** (under `General`) for a lightweight FPS counter, or **Standard** / **Advanced** for frame-time statistics.

## Configuration Backup & Recovery

- Compilium stores its authoritative settings in `config/compilium-settings.dat` with an automatic backup at `config/compilium-settings.dat.bak`.
- Legacy `config/compilium-client.toml` files are preserved as `.pre-forge-<sha256>.bak` before Forge loads them.
- In Video Settings, Compilium settings and Embeddium/Vanilla settings must be applied separately; if a mixed-store edit is attempted, Compilium preserves your pending edits and prompts you to apply one group at a time or click **Undo**.
