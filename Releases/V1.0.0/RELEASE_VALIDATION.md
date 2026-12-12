# Compilium V1.0.0 — Release Validation

## Inherited Automated Test Evidence (`CompiliumForge1.20.1`)

- **Root Suite (`build/test-results/test`)**: `29` XML suites, `212` tests, `0` failures, `0` errors, `0` skipped (`2026-12-12 17:18:04`).
- **Renderer Suite (`genesis-renderer/build/test-results/test`)**: `49` XML suites, `308` tests, `0` failures, `0` errors, `0` skipped (`2026-12-12 17:19:38`).
  - Includes overlay mode matrix, minimal overlay FPS regression, production readout, frame-rate window, config service integration, transaction coordinator rollback/recovery, and mod compatibility tests.

## Direct Binary & Packaging Verification (2026-12-12)

- **JAR Integrity**: `1,159` entries verified via `System.IO.Compression.ZipFile`.
- **Bytecode Target**: Java 17 (`CompiliumForge1.20.1` + JDK `17.0.17.10-hotspot`).
- **Manifest & Mixins**: `META-INF/MANIFEST.MF` declares `MixinConfigs: embeddium.mixins.json,compilium.mixins.json`; both JSON configs and `embeddium-refmap.json` are present at JAR root.
- **Metadata (`META-INF/mods.toml`)**:
  - `compilium` `1.0.0`, `forge` `[47,)`, `minecraft` `[1.20.1,1.21)`, `side="CLIENT"`, `displayTest="IGNORE_ALL_VERSION"`.
  - `embeddium` `0.3.31+mc1.20.1`, `rubidium` `0.7.1`.
  - Optional `oculus` `(1.6.15,)`; incompatible `textrues_embeddium_options`, `sodiumextras`, `chloride`.
- **Nested Dependency**: `META-INF/jarjar/metadata.json` -> `io.github.llamalad7:mixinextras-forge:0.3.5` (`[0.3.5,)`).
- **Bundled Notices in JAR**: `COMPILIUM-LICENSE`, `COMPILIUM-THIRD-PARTY-NOTICES.md`, `COPYING`, `COPYING.LESSER`, `licenses/rso.txt`.

## Isolated Source Reproducibility Verification (2026-12-12)

- **Archive**: `source/compilium-1.0.0-source.zip` (`git archive 53f6138:Compilium` from `Compilium-publication-workspace`).
- **Command**: `.\gradlew.bat --no-daemon reobfJar` with JDK `17.0.17.10-hotspot` in an isolated scratch directory.
- **Result**: `BUILD SUCCESSFUL in 1m` (`12 actionable tasks: 12 executed`).
- **Comparison vs RC.2**: `1,159` entries in both; `0` missing/extra entries; `0` `.class`, `.json`, `.toml`, or `.png` size differences; only 7 text files differ in LF vs CRLF line endings (`2,495,774` bytes vs `2,495,502` bytes).
- **Restricted Files & Secrets Screening**: Confirmed `embeddium_mappings_1.20.1.txt` is absent from `compilium-1.0.0-source.zip` and `Compilium-publication-workspace`.
