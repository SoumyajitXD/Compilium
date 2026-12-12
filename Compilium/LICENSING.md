# Licensing & Distribution Architecture — Compilium V1.0.0

> **Scope Disclaimer:** This document is an evidence-backed engineering compliance review of the Compilium V1.0.0 source tree and build outputs. It is not formal legal advice.

## 1. Repository-Wide License Scope

The root [`../LICENSE`](../LICENSE) file at the top level of the `SoumyajitXD/Compilium` repository contains the **Apache License 2.0** for original Compilium-authored code. It does **not** relicense upstream third-party code incorporated into `Compilium/genesis-renderer/`.

Inside `Compilium/`, license boundaries are defined per component as follows:

| Component / Path | License | Copyright / Upstream |
| --- | --- | --- |
| `src/` (Compilium core, tests, `devBenchmark`, `jmh`, `historicalDev10`) | `Apache-2.0` | Copyright © 2026 Soumyajit Biswas |
| `genesis-renderer/src/compilium/` & `genesis-renderer/src/main/java/org/compilium/` | `Apache-2.0` | Copyright © 2026 Soumyajit Biswas |
| `genesis-renderer/src/test/`, `src/devBenchmark/`, `src/historicalDev10/` | `Apache-2.0` | Copyright © 2026 Soumyajit Biswas |
| `neutral-benchmark-recorder/`, `scripts/`, `tools/` | `Apache-2.0` | Copyright © 2026 Soumyajit Biswas |
| `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/*`, `net/caffeinemc/mods/sodium/*`, `org/embeddedt/embeddium/*`, `genesis-renderer/src/{compat,legacy}/` | `LGPL-3.0-only` | Embeddium (`dee0ebde6aea8b158613cd3b8ea5cdf0c1f6a9bf`), Rubidium, Sodium |
| Options-screen portions derived from Reese's Sodium Options | `MIT` | Copyright © 2021 FlashyReese (`LICENSES/MIT-RSO.txt`) |
| `org/embeddedt/embeddium/taint/scanning/ClassConstantPoolParser.java` | `BSD-3-Clause` | Copyright © 2000–2011 INRIA, France Telecom (`LICENSES/BSD-3-Clause-INRIA.txt`) |
| `me/jellysquid/mods/sodium/client/util/sorting/MergeSort.java` | `Apache-2.0` + CERN permission notice | Copyright © 2002–2017 Sebastiano Vigna; Copyright © 1999 CERN |
| `me/jellysquid/mods/sodium/client/gl/shader/ShaderWorkarounds.java` | `Apache-2.0` | Copyright © 2020 Grondag |
| Bundled Jar-in-Jar `mixinextras-forge-0.3.5.jar` | `MIT` | Copyright © 2022–present LlamaLad7 (`LICENSES/MIT-MixinExtras.txt`) |

## 2. Combined Work & LGPL-3.0 Section 4 Compliance

`genesis-renderer/` produces a single combined mod JAR (`compilium-1.0.0.jar`) that integrates the `LGPL-3.0-only` Embeddium-derived renderer with `Apache-2.0` Compilium subsystems (`src/compilium/`) and declares `license="Apache-2.0 AND LGPL-3.0-only"` in `META-INF/mods.toml`.

Under **LGPL-3.0 Section 4 (Combined Works)**:
1. **Notices & License Texts:** The combined JAR ships `COPYING` (GPL-3.0), `COPYING.LESSER` (LGPL-3.0), `COMPILIUM-LICENSE` (Apache-2.0), `COMPILIUM-THIRD-PARTY-NOTICES.md`, `licenses/rso.txt`, and `META-INF/jarjar/mixinextras-forge-0.3.5.jar` (which includes `LICENSE_MixinExtras`).
2. **Modification & Recombination:** Because Java bytecode in a single Minecraft Forge mod JAR is statically/directly linked at compile time, recipients exercise their Section 4(d)(0) right to modify the LGPL-3.0-only renderer and recombine it with Compilium by rebuilding from the complete corresponding source published in this repository:
   ```bash
   cd genesis-renderer
   ./gradlew --no-daemon test reobfJar
   ```
3. **No Anti-Reverse-Engineering Restrictions:** Neither Compilium's Apache-2.0 license nor any accompanying documentation restricts reverse engineering for debugging modifications to the covered library.

## 3. Excluded Restricted Inputs

Official Mojang Minecraft client obfuscation mappings (`client_mappings` for `1.20.1`) are governed by the Minecraft EULA and are **not** redistributed in this repository, source archives, or built JARs. `genesis-renderer/buildSrc` retrieves them directly from Mojang's official version manifest into `$GRADLE_USER_HOME/caches/embeddium-mappings/` (outside the repository) and verifies both SHA-1 and pinned SHA-256 checksums.

## 4. License Texts Directory

Full texts of all applicable licenses are stored in [`LICENSES/`](LICENSES/):
- [`LICENSES/Apache-2.0.txt`](LICENSES/Apache-2.0.txt)
- [`LICENSES/LGPL-3.0-only.txt`](LICENSES/LGPL-3.0-only.txt)
- [`LICENSES/GPL-3.0-only.txt`](LICENSES/GPL-3.0-only.txt)
- [`LICENSES/MIT-RSO.txt`](LICENSES/MIT-RSO.txt)
- [`LICENSES/MIT-MixinExtras.txt`](LICENSES/MIT-MixinExtras.txt)
- [`LICENSES/BSD-3-Clause-INRIA.txt`](LICENSES/BSD-3-Clause-INRIA.txt)
