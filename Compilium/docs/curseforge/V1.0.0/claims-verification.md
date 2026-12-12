# Claims verification — publication blocked

Evidence reviewed 2026-12-12. The page is a candidate-specific editorial draft, not a qualified V1.0.0 release. Current workspace files contain uncommitted changes and may differ from either artifact. Presence of a class, setting or offline test is not proof of live behavior.

| Claim | Evidence | Qualification |
|---|---|---|
| Minecraft Java 1.20.1, Forge, client, Java 17 | `dist/dev21/development-report.md`, `dist/dev21/manual-test-guide.md`, candidate JAR `META-INF/mods.toml`; `genesis-renderer/build.gradle.kts` | Target 1.20.1 only; metadata ranges do not prove other versions. |
| Combined Embeddium-derived renderer; no separate Embeddium or Rubidium for Dev.21 | `dist/dev21/compilium-1.0.0-dev.21.jar` metadata and packaged renderer classes; `genesis-renderer/src/main/resources/META-INF/mods.toml`; `docs/licensing-audit.md` | This applies only to Dev.21, not every local JAR. |
| Distinct root JAR requires separate Embeddium | `build/libs/compilium-1.0.0.jar`, SHA-256 `d2acff9b0a9a85d6b0b0aa662d8690c0d5712c0f1b9e804fc893c7ff76ef5ff2`: metadata requires Embeddium [0.3.31,0.4); contains no `me/jellysquid/mods/sodium/` or `org/embeddedt/embeddium/` renderer classes | Version label 1.0.0 does not establish final selection or release readiness. Never combine its instructions with Dev.21. |
| Video settings, dashboard, HUD, frame diagnostics | `dist/dev21/manual-test-guide.md`; `genesis-renderer/src/compilium/java/com/soumyajit/compilium/client/CompiliumVideoOptionsIntegration.java`; `diagnostics/FrameTimeStatistics.java` | Static/offline support; frame hook and UI workflows still require in-game testing. GPU telemetry is unsupported. |
| Adaptive actions and visual quality trade-off | `genesis-renderer/src/compilium/java/com/soumyajit/compilium/client/DiagnosticAdaptiveRuntime.java`; `docs/adaptive-engine-design.md`; `dist/dev21/manual-test-guide.md` | Conditional on user permissions/profile and diagnostics; manual guide calls for Unlimited FPS and VSync off. No guarantee of activation or benefit. |
| Mixed-store Apply limitation | `dist/dev21/known-limitations.md` and `genesis-renderer/src/compilium/java/com/soumyajit/compilium/client/VideoOptionsTransactionCoordinator.java` | Apply stores separately; Undo clears all pending edits. |
| Oculus optional; specified mods incompatible | Dev.21 JAR `META-INF/mods.toml`; `dist/dev21/known-limitations.md` | Optional metadata is not shader compatibility evidence; runtime qualification remains open. |
| Performance results | `docs/CAIE_RECONSTRUCTION_2026-12-06.md`, `docs/RELEASE_VALIDATION.md`, `dist/dev21/development-report.md` | No qualified in-game comparison for Dev.21. Historical reports refer to different builds; 511 offline tests reported do not demonstrate runtime performance. |
| Attribution | Dev.21 JAR metadata and notices; `docs/licensing-audit.md`, `THIRD_PARTY_NOTICES.md`, `genesis-renderer/COMPILIUM-THIRD-PARTY-NOTICES.md` | Apache-2.0 and LGPL-3.0-only metadata; provenance, complete corresponding source and notices must be audited for the actual distribution. Project-page credit is not a substitute for license compliance. |

## Release identity and disposition

`dist/dev21/compilium-1.0.0-dev.21.jar` is SHA-256 `0143c01ad98d799f8324eb796b120ecc1cc4f27d6b82b3369d9d822fa6c363d6`. Its report explicitly says PRIVATE EXPERIMENTAL, RUNTIME NOT QUALIFIED, NOT FOR PUBLIC DISTRIBUTION. The historical November runtime session in `docs/RUNTIME_QUALIFICATION_2026-11-03.md` is partial, lacks independently recorded launch hash and is not evidence of this candidate. The root 1.0.0 JAR and the combined Dev.21 JAR have incompatible installation models. The selected final JAR, public licensing package and final compatibility are unresolved. No official CurseForge URL was found through public search; that does not establish that no project exists.

Omitted: guaranteed FPS, lower memory, measured smoother pacing, universal compatibility, stable/public release, verified shader support, and automatic quality-preserving optimization. Concept artwork is disclosed on the page.
