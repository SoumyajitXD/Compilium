# Embeddium snapshot provenance

The user supplied `<compilium-root>\EmbeddiumSourceCode\embeddium-20.1-forge`. It is an extracted source tree without `.git` metadata. Its original archive provenance is not established. A subsequent complete content comparison, documented below, matches the official `20.1/forge` branch at a specific commit after line-ending normalization. Do not present the `base_mc_version_commit` property as this snapshot's commit: its name indicates a separate base reference and it has not been independently resolved.

Local `gradle.properties` identifies `mod_version=0.3.31`, Minecraft `1.20.1`, Forge `47.3.0`, Parchment `2023.09.03-1.20.1` and `base_mc_version_commit=0263cc2ffd33599aa90d5b226242035459e45ee7`. The source targets Java 17. The README describes a Sodium-derived project and credits JellySquid and CaffeineMC, Asek3, XFactHD, Pepper, CelestialAbyss and input-Here; see the original for complete wording. It identifies Reese's Sodium Options-derived screen code and its MIT notice.

Selected SHA-256 fingerprints from the unchanged snapshot:

| File | SHA-256 |
| --- | --- |
| `gradle.properties` | `767163c52c08b14d47b6419398c80cdf7ad06c7ba78f75575750cd729ea6968a` |
| `build.gradle.kts` | `a7b7249b03e034e36636649f8ff9670e8001c650ff7b550351b2339521179a17` |
| `COPYING` | `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986` |
| `COPYING.LESSER` | `e3a994d82e644b03a792a930f574002658412f62407f5fee083f2555c5f23118` |

These hashes identify individual files, not the entire tree. Before distribution, generate a complete manifest of source paths and hashes. Preserve the supplied snapshot unchanged and record the derived tree and patches separately.

## Official branch content comparison

On 2026-12-08, a fresh, shallow clone of the official [Embeddium GitHub repository](https://github.com/FiniteReality/embeddium), explicitly selecting branch `20.1/forge`, resolved to commit `dee0ebde6aea8b158613cd3b8ea5cdf0c1f6a9bf` (2024-09-29, “Update Modern UI scale hook”). The clone is a reference copy; the supplied snapshot was not modified.

The comparison enumerated all 552 tracked paths using `git ls-files -z`, compared them with all files in the snapshot, and compared each file's bytes after replacing CRLF byte pairs with LF in both copies. All 552 normalized contents matched, with no missing or additional snapshot files. Six files matched byte-for-byte; 546 had different raw bytes. The normalization was applied to every file, including non-text files, so the result is a normalized-content comparison rather than a claim that every raw-byte difference has been independently classified as a text line-ending conversion.

This establishes equivalence under the stated comparison to that branch-tip tree, not independent proof of how the snapshot was obtained or that it is byte-for-byte identical to a published 0.3.31 release artifact. The commit postdates the 0.3.31 release; the version property alone cannot establish identical release API or binary behavior. The snapshot is not itself a Git checkout and its exact origin remains unverified.

See `licensing-audit.md` for license evidence, unresolved obligations and source distribution requirements. No claim of a completed integration follows from this comparison.

## Comparison with the locally available 0.3.31 binary

The stable reference inspected was `embeddium-0.3.31+mc1.20.1.jar` from the preserved Dev.2 Forge test instance. Its `mods.toml` declares `0.3.31+mc1.20.1`; the experimental combined artifact initially declares the Embeddium version through `${file.jarVersion}` while its manifest has no `Implementation-Version`. Forge's actual fallback and dependency matching must therefore be tested; do not infer the intended Embeddium version from the filename. Both the stable reference and initial integration have the same optional Oculus dependency range `(1.6.15,)` and the same TexTrue's Embeddium Options incompatibility gate.

A class-entry comparison restricted to `me/jellysquid/mods/sodium/` and `org/embeddedt/embeddium/` found 574 stable classes and 589 integrated classes: 573 common names, one removed (`me/jellysquid/mods/sodium/client/quirks/QuirkManager.class`) and 16 added. Added names include `TerrainRenderPass$TerrainRenderPassBuilder`, sprite transparency classes and game-test classes. A class-file comparison of declared public/protected member names and JVM descriptors across the 573 common names found removals in `RenderSection`: `containsTranslucentGeometry()Z`, `getSortState()Lorg/embeddedt/embeddium/render/chunk/sorting/TranslucentQuadAnalyzer$SortState;`, and `setSortState(Lorg/embeddedt/embeddium/render/chunk/sorting/TranslucentQuadAnalyzer$SortState;)V`; and `RenderSectionFlags.HAS_TRANSLUCENT_DATA:I`. These are binary-level differences, not proof that a consumer calls them. The check does not account for inherited members, changed visibility, superclass/interface changes, constant values, method behavior, or non-public members targeted by Mixins; it is not a complete ABI compatibility assessment. Exact behavior and source changes in chunk meshing, lifecycle and configuration remain to be analyzed.

The integrated `ShaderModBridge` reflectively resolves `net.irisshaders.iris.api.v0.IrisApi.getInstance`, `isShaderPackInUse` and `openMainIrisScreenObj(Object)`; `EmbeddiumVideoOptionsScreen` uses that bridge to offer the shader screen. The locally available `<compilium-root>\validation\oculus-1.8.0\mods\oculus-mc1.20.1-1.8.0.jar` has SHA-256 `0945df0cba0f62b3901dd80c3268e5311b770ece78c78037a45db12ac0425fef`. Its metadata declares optional client-side Embeddium `[0.3.1,)` and provides `iris`. Its IrisApi class contains the two expected bridge method names. A byte-string scan of all Oculus class files found 96 distinct Sodium/Embeddium class-like paths, all represented as class entries in the experimental artifact, and no occurrences of the five removed member/class names listed above. This is not an exhaustive constant-pool, descriptor, Mixin injection-point, reflection, behavioral or runtime check. The required `mixins.oculus.compat.sodium.json` sets `defaultRequire` to 1 and includes extensive chunk, shader, shadow, options, vertex-format and world-renderer hooks. Oculus compatibility and shader runtime behavior remain unproven. The official upstream comparison could not be evaluated from the locally shallow clone because the specified older commit object is absent.
