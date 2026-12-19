# Compilium V1.0.2 — Forge 1.20.1

Latest stable release for Minecraft Java Edition 1.20.1 (Forge, Java 17, client-side). V1.0.1 was not publicly released; V1.0.2 includes its cumulative engineering improvements and the new minimal logo.

## Artifact

| File | Size | SHA-256 |
| --- | ---: | --- |
| [compilium-1.0.2.jar](compilium-1.0.2.jar) | 2,239,925 bytes | `8c0ed4846ddae6dd9a1517149de3a163d757386671eb06509aaa4509246ab91b` |

The versioned JAR is a byte-identical copy of the developer-uploaded JAR in `Releases/`; no rebuild was performed.

## Highlights

- Refined CAIE operation, movement-aware observations, interruption and recovery behavior, and bounded reversible optimization trials.
- Separated behavior profiles and FPS targets; improved transactional configuration and recommended core optimizations.
- Improved frame-interval statistics, diagnostic reporting, GPU query handling, and selected hot-path allocation costs.
- Refreshed the minimal Compilium logo; V1.0.2 preserves V1.0.1 functionality.

See [CHANGELOG.md](CHANGELOG.md) for the complete V1.0.1 and V1.0.2 change summaries.

## Installation

Install Minecraft 1.20.1 with Forge and Java 17. Remove older Compilium JARs and incompatible renderer mods (including standalone Embeddium and Rubidium), then place the new JAR in the instance's `mods` directory. Oculus is optional.

## Source & licenses

The published source tree is [Compilium/ at commit 2751db3](https://github.com/SoumyajitXD/Compilium/tree/2751db3ff6a2308dd6a66c9ad91e0c65d767a401/Compilium). See [build instructions](BUILD_INSTRUCTIONS.md), [licensing](LICENSING.md), [third-party notices](THIRD_PARTY_NOTICES.md), and [license texts](licenses/). The source link points to the published repository snapshot; binary reproducibility was not independently established during this documentation update.
