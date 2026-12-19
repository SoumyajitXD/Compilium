# Compilium 1.0.1 development sources (Minecraft Forge 1.20.1)

**Compilium** is a client-side performance optimization mod for Minecraft Java Edition 1.20.1 (Forge). It combines Compilium's adaptive optimization, frame-pacing, configuration transaction, compatibility, and diagnostics subsystems with an integrated, modified **Embeddium**-derived renderer (`genesis-renderer/`).

The development sources include configurable core optimizations, CAIE, performance telemetry and graphics controls. The integrated reobfuscated renderer JAR provides Embeddium/Rubidium compatibility metadata and should replace overlapping renderer replacements. Final runtime approval requires developer testing of the exact release artifact.

> **Upstream Attribution:** The integrated renderer under `genesis-renderer/` is derived from [Embeddium](https://github.com/FiniteReality/embeddium) (branch `20.1/forge`, revision `dee0ebde6aea8b158613cd3b8ea5cdf0c1f6a9bf`), which itself derives from Rubidium and Sodium. See [LICENSING.md](LICENSING.md), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), [SOURCE_PROVENANCE.md](SOURCE_PROVENANCE.md), and [MODIFICATIONS.md](MODIFICATIONS.md).

## Repository Layout

- `src/` — Core Compilium modules, unit/regression tests, JMH benchmarks, and preserved `historicalDev10` regression sources.
- `genesis-renderer/` — Integrated Embeddium-derived renderer (`LGPL-3.0-only`) combined with `src/compilium/` (`Apache-2.0`) to produce the combined `compilium-1.0.1.jar`.
- `neutral-benchmark-recorder/` — Separate Forge workload-driving/recording subproject with no dependency on Compilium production packages.
- `scripts/` — Offline qualification and contract-audit utilities.
- `docs/` — Architecture, compatibility, provenance, and licensing documentation.

## Building from a Fresh Clone

### Prerequisites

- **Java 17 (JDK 17)** — Required for both the Gradle JVM and Java compilation (`JAVA_HOME` must point to JDK 17; newer JDKs such as Java 21/25 are not supported by ForgeGradle 6 / ModDevGradle LegacyForge).
- **Network access on first build** — Required to resolve Gradle, Forge, Minecraft, Fabric API metadata, and official Mojang `client_mappings` (verified by SHA-1 and pinned SHA-256 into `$GRADLE_USER_HOME/caches/embeddium-mappings/embeddium_mappings_1.20.1.txt`; never committed to Git).

### 1. Integrated Renderer & Combined Mod Build (`genesis-renderer/`)

The combined production mod JAR is built by `genesis-renderer/`:

```bash
cd genesis-renderer
./gradlew --no-daemon test reobfJar
```

On Windows PowerShell:

```powershell
$env:JAVA_HOME = "C:\Path\To\jdk-17"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
Push-Location genesis-renderer
.\gradlew.bat --no-daemon test reobfJar
Pop-Location
```

### 2. Root Compilium Build & Regression Suite

```bash
./gradlew --no-daemon build verifyProductionJar
```

> **Note on Forge versions:** The root project targets Forge `47.4.29` (ForgeGradle `6.0.54`, Gradle `8.8`), while `genesis-renderer/` retains upstream Embeddium's pinned Forge `47.3.0` (ModDevGradle LegacyForge `2.0.63-beta`, Gradle `8.10`). Both target `forge_version_range=[47,)` on Minecraft `1.20.1` with Java 17.

- **Build & Recombination Guide:** See [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md) for full details on Java 17 requirements, pinned Mojang mapping verification, and modifying/recombining the `LGPL-3.0-only` renderer.

## Licensing Summary

Compilium is distributed under the **`Apache-2.0 AND LGPL-3.0-only`** licensing framework:

- **Original Compilium code**: `Apache-2.0` (Copyright © 2026 Soumyajit Biswas).
- **Integrated Embeddium/Sodium/Rubidium renderer**: `LGPL-3.0-only`.
- **Additional third-party components**: MIT (Reese's Sodium Options, MixinExtras Forge 0.3.5), BSD-3-Clause (ASM `ClassConstantPoolParser`), Apache-2.0 + CERN notice (`MergeSort`), Apache-2.0 (`ShaderWorkarounds`).

See [LICENSING.md](LICENSING.md) (Compilium Open Source License Notice), [NOTICE](NOTICE), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), [MODIFICATIONS.md](MODIFICATIONS.md), [SOURCE_PROVENANCE.md](SOURCE_PROVENANCE.md), and [LICENSES/](LICENSES/) for full details.
