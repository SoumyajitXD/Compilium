# Compilium — Software License and Distribution Terms

Copyright © 2026 Soumyajit Biswas (SoumyajitXD).

Compilium is an open-source Minecraft performance optimization project incorporating independently developed software and third-party open-source components.

### Licensing framework

Original Compilium software is licensed under the Apache License, Version 2.0, except where otherwise identified.

Embeddium-derived components and applicable modifications remain licensed under the GNU Lesser General Public License, Version 3.0 only.

Additional third-party components remain governed by their respective licenses.

The principal licensing expression is:

`Apache-2.0 AND LGPL-3.0-only`

### Use, modification and distribution

Users and developers may use, reproduce, modify, fork and redistribute Compilium, including for commercial purposes, subject to the applicable component licenses.

Distributors must preserve required copyright notices, attribution, applicable license texts, modification notices and corresponding-source materials.

Recipients retain their applicable rights to modify, rebuild and recombine LGPL-covered components, including reverse engineering for debugging such modifications as permitted by the governing license.

### Modpack inclusion

Compilium may be included in public, private, commercial and non-commercial modpacks, subject to applicable licensing and platform requirements.

Separate authorization is not required for activities already permitted by the applicable software licenses.

Maintainers are encouraged to distribute official builds and provide appropriate attribution.

### Project identity and branding

Software licensing does not independently grant trademark or branding rights beyond those expressly provided by the applicable licenses or law.

Reasonable use of the Compilium name for attribution, compatibility information and identification of the project's origin is permitted.

Unofficial distributions must not falsely claim official affiliation or endorsement.

Branding assets remain governed by their respective applicable license notices.

### Third-party components

Third-party components retain their applicable copyright notices and software licenses.

The governing licenses, third-party attribution, modification notices and source provenance must be preserved as required.

### Corresponding source

Corresponding source code, build instructions and applicable recombination materials are provided through the official repository and release distributions.

Repository:

https://github.com/SoumyajitXD/Compilium

Forge 1.20.1 source:

https://github.com/SoumyajitXD/Compilium/tree/Forge1.20.1

Release distributions:

https://github.com/SoumyajitXD/Compilium/releases

### Warranty and liability

Compilium is provided AS IS, subject to the warranty disclaimers and limitations of liability contained in its governing licenses and applicable law.

Specific performance improvements, uninterrupted operation and universal compatibility are not guaranteed.

### Independence

Compilium is an independent community-developed project and is not affiliated with or endorsed by Mojang Studios, Microsoft or the Embeddium development team.

### Governing terms

This notice describes Compilium's licensing framework. It does not replace the complete standard license texts or impose additional restrictions on rights granted by those licenses.

If any provision conflicts with a component's governing license, the governing license takes precedence.

Developed and maintained by SoumyajitXD.

Copyright © 2026 Soumyajit Biswas.

---

## Component & Combined-Work Reference

### Repository-Wide License Scope

The root `LICENSE` file contains the **Apache License 2.0** for original Compilium-authored code. It does **not** relicense upstream third-party code incorporated into `Compilium/genesis-renderer/`.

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

### Combined Work & LGPL-3.0 Section 4 Recombination

`genesis-renderer/` produces the combined mod JAR (`compilium-1.0.0.jar`) integrating the `LGPL-3.0-only` Embeddium-derived renderer with `Apache-2.0` Compilium subsystems (`src/compilium/`) and declares `license="Apache-2.0 AND LGPL-3.0-only"` in `META-INF/mods.toml`.

1. **Notices & License Texts in JAR:** `COPYING` (GPL-3.0), `COPYING.LESSER` (LGPL-3.0), `COMPILIUM-LICENSE` (Apache-2.0), `COMPILIUM-THIRD-PARTY-NOTICES.md`, `licenses/rso.txt`, and `META-INF/jarjar/mixinextras-forge-0.3.5.jar` (`LICENSE_MixinExtras`).
2. **Modification & Recombination:** Recipients may modify the `LGPL-3.0-only` renderer and recombine it with Compilium by rebuilding from the corresponding source:
   ```bash
   cd genesis-renderer
   ./gradlew --no-daemon test reobfJar
   ```
3. **Excluded Restricted Inputs:** Official Mojang Minecraft `1.20.1` `client_mappings` are governed by the Minecraft EULA and are **not** redistributed. `genesis-renderer/buildSrc` downloads and verifies them (SHA-1 and pinned SHA-256) at build time.

### License Texts Directory

Full texts of all applicable licenses are stored in `LICENSES/`:
- `LICENSES/Apache-2.0.txt`
- `LICENSES/LGPL-3.0-only.txt`
- `LICENSES/GPL-3.0-only.txt`
- `LICENSES/MIT-RSO.txt`
- `LICENSES/MIT-MixinExtras.txt`
- `LICENSES/BSD-3-Clause-INRIA.txt`
