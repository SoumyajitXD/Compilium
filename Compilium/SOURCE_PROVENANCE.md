# Source Provenance — Compilium V1.0.0

## 1. Original Compilium Code (`Apache-2.0`)

All files under the following locations are original Compilium-authored code (Copyright © 2026 Soumyajit Biswas):

- `src/main/`, `src/devBenchmark/`, `src/jmh/`, `src/test/`, `src/historicalDev10/`
- `genesis-renderer/src/compilium/java/com/soumyajit/compilium/` (95 Java files)
- `genesis-renderer/src/main/java/org/compilium/diagnostics/` (`CaptureRequests.java`, `TextureDiagnostics.java`)
- `genesis-renderer/src/main/resources/assets/compilium/`, `compilium-logo.png`, `compilium.mixins.json`
- `genesis-renderer/src/test/` (49 JUnit test files)
- `genesis-renderer/src/devBenchmark/` (7 benchmark/replay files)
- `genesis-renderer/src/historicalDev10/` (26 preserved `dev.10` regression files)
- `neutral-benchmark-recorder/`, `scripts/`, `tools/`

## 2. Integrated Upstream Renderer (`LGPL-3.0-only` + Third-Party Notices)

The `genesis-renderer/` subproject is derived from:

- **Repository:** https://github.com/FiniteReality/embeddium
- **Branch:** `20.1/forge`
- **Verified Revision:** `dee0ebde6aea8b158613cd3b8ea5cdf0c1f6a9bf` (2024-09-29)
- **Declared License:** `LGPL-3.0-only` (with embedded third-party notices listed in `THIRD_PARTY_NOTICES.md`)

All 552 upstream files were verified against `dee0ebde6aea8b158613cd3b8ea5cdf0c1f6a9bf` after line-ending normalization. Of those:
- **532 upstream files** remain unmodified in `genesis-renderer/src/{main,compat,legacy}/` (plus `buildSrc/`, `COPYING`, `COPYING.LESSER`, shaders, and textures).
- **20 upstream files** (12 Java, 8 resource files) were modified for Compilium integration; see [`MODIFICATIONS.md`](MODIFICATIONS.md).

## 3. Build & Runtime Dependencies (Retrieved at Build Time, Not Redistributed)

- **Minecraft 1.20.1 & Official Client Mappings (`client_mappings`):** Retrieved at build time from Mojang (`https://launchermeta.mojang.com/mc/game/version_manifest_v2.json`) and verified by SHA-1 (`6c48521eed01fe2e8ecdadbd5ae348415f3c47da`) and pinned SHA-256 (`67bfc33ef0c7103f002d6ac134f8eddd3d67e2ce45d266e83816d1a2e2c9b01d`). Excluded from Git, source archives, and distributed JARs.
- **Minecraft Forge:** `47.4.29` (root project) and `47.3.0` (integrated renderer).
- **Compile-only / Annotation Processors:** Fabric API modules (`0.91.0+1.20.1`), Fabric Loader (`0.15.11`), JetBrains Annotations (`24.1.0`), Lombok (`1.18.30`), Sponge Mixin, MixinExtras Common (`0.3.5`), compat mods (CodeChickenLib, Immersive Engineering, Brandon's Core).
- **Bundled Jar-in-Jar:** `io.github.llamalad7:mixinextras-forge:0.3.5` (MIT).
