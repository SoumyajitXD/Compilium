# Dev.13 licensing audit (pre-integration)

Status: **incomplete; publication blocked pending artifact-specific review**. This records observed license evidence and a proposed distribution approach, not a legal conclusion or a claim that a particular JAR complies.

## Scope and findings

The recovered Dev.12 Git repository declares Apache-2.0 in `gradle.properties`, `README.md` and `LICENSE`. The separate user-specified `CompiliumForge1.20.1` directory declares `All Rights Reserved`; it must not be treated as the same licensing evidence. Preserve the Git project's license and copyright notices, and do not silently relicense either tree. Assess provenance and rights before copying any material unique to the other tree.

The downloaded Embeddium snapshot's README states LGPL version 3 and its `src/main/resources/META-INF/mods.toml` declares `LGPL-3.0-only`. It contains `COPYING.LESSER` (LGPL 3) and `COPYING` (GPL 3). The LGPL text incorporates GPL terms; the presence of the GPL text alone does not establish that the entire project is independently GPL-only. Source-level changes to the LGPL library must retain applicable notices, carry modification notices and be conveyed under the applicable terms. Combining independently licensed code demands analysis of the actual integration and how users can modify and replace the LGPL component; a single JAR alone does not resolve those obligations.

The snapshot README identifies the Sodium lineage and names its contributors, and states that parts of its options screen derive from Reese's Sodium Options, MIT licensed; the complete FlashyReese copyright and permission notice is at `src/main/resources/licenses/rso.txt`. Additional file-level notices observed are listed in `THIRD_PARTY_NOTICES.md`. They must be preserved even if the enclosing project has a different license.

## Preliminary dependency inventory

| Material | Evidence | Distribution status / action |
| --- | --- | --- |
| Embeddium and Sodium-derived code | snapshot README and `mods.toml` | LGPL-3.0-only as declared; preserve source notices, license texts, modifications and corresponding source |
| Reese's Sodium Options-derived code | README and `licenses/rso.txt` | MIT; include complete notice and permission text with relevant copies |
| ASM-derived parser | `ClassConstantPoolParser.java` header | Three-condition BSD-style text; reproduce full notice, conditions and disclaimer in binary documentation |
| MergeSort | `MergeSort.java` header | Apache-2.0 Sebastiano Vigna notice plus CERN permission notice; preserve full notices and Apache license |
| ShaderWorkarounds | file header | Apache-2.0, Copyright 2020 Grondag; preserve notice and Apache license |
| MixinExtras Forge 0.3.5 | upstream `build.gradle.kts`: `jarJar` and implementation | Potential bundled dependency; inspect actual resolved artifact, license and nested JAR before distribution |
| Fabric API modules, loader, annotations, Lombok, Mixin processors, compatibility mods | upstream build declares compile-only or annotation-processor configurations | Do not assume shipped; verify the final resolved dependency graph, resources and binary contents; review licenses if included |
| Minecraft, Forge, mappings, LWJGL and natives | platform/build dependencies | Distribution status and terms not established by this audit; do not copy game files or natives without separate verification |

This inventory is preliminary, not a full transitive or asset audit. Inspect final JAR entries and all source files, embedded libraries, generated code, resources and assets against the actual resolved build. In particular, references to a dependency in a Gradle configuration do not prove it is present in the artifact.

## Corresponding-source and replacement plan

Before any external distribution, preserve the exact upstream snapshot and create a traceable, versioned record of every modification. Supply the applicable LGPL and GPL license texts, required third-party notices, complete corresponding source for the covered library and modifications, build scripts and instructions, dependencies and precise versions sufficient to reproduce the shipped binary. Determine which additional source or object/application code is needed to let recipients recombine the application with a modified library under LGPL section 4; demonstrate that this replacement works with the actual packaged design. Provide installation information where applicable under the license. Record how the source and replacement materials accompany or remain available with each binary distribution, and ensure no distribution terms prohibit the reverse engineering permitted by the LGPL. Do not assume a source URL, a source archive, or Java class replacement alone satisfies every condition.

Apache-2.0 project code and LGPL-3.0-only upstream material should retain their respective notices and applicable terms; the boundary and distribution approach require review of the final combined work. Obtain qualified legal review where needed. No release should proceed until the dependency and source audit, notices, exact source correspondence and practical replacement test are complete.

Primary references: [LGPL v3](https://www.gnu.org/licenses/lgpl-3.0.html), [GPL v3](https://www.gnu.org/licenses/gpl-3.0.html), [GNU GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html), and [Embeddium repository](https://github.com/FiniteReality/embeddium). Local snapshot texts and source headers control this investigation's observations.

## Artifact-specific examination of the preserved experimental candidate

The preserved `compilium-1.0.0-dev.13.jar` (SHA-256 `54aaac1c39f1046606e908577469f8a7986a841f2fa8ff505773d9d145b86493`) contains `COMPILIUM-LICENSE`, `COMPILIUM-THIRD-PARTY-NOTICES.md`, `COPYING`, `COPYING.LESSER`, and `licenses/rso.txt`. The packaged notices themselves say their third-party inventory is incomplete. In particular, the full ASM-derived BSD-style and CERN notices identified above must be confirmed in materials accompanying the binary, along with all applicable notices for the actual resources and bundled dependencies.

Jar-in-Jar metadata identifies `io.github.llamalad7:mixinextras-forge:0.3.5`, range `[0.3.5,)`, at `META-INF/jarjar/mixinextras-forge-0.3.5.jar`. The nested JAR contains `LICENSE_MixinExtras`, an MIT license with Copyright 2022-present LlamaLad7. Presence of a nested license is evidence of inclusion, not a complete transitive compliance review.

The preserved source ZIP has 683 entries and includes the Gradle wrapper JAR and properties. This count and wrapper presence do not establish corresponding-source completeness, provenance of every component, availability of build dependencies, or compliance. The project must preserve exact source changes and build instructions and verify that recipients can exercise their modification and recombination rights in practice. LGPL section 4 requires the applicable notices and permitted reverse engineering for debugging modifications, and either corresponding application code in a form suitable for recombination or a suitable shared-library mechanism, subject to that section's terms. The precise legal characterization of this source-level combined work and the required accompanying materials remain unresolved; do not represent the ZIP as sufficient on its own.

A proposed technical test is to copy the exact checkpoint into a disposable worktree, make a visible harmless change to an Embeddium-derived source file, rebuild the combined JAR using its documented wrapper and dependencies, verify the change in the rebuilt JAR, and discard the test worktree. This test is not yet demonstrated and would not by itself resolve all legal obligations. Preserve the unmodified production source and artifact. No public distribution should proceed until source correspondence, notices, build availability, recombination and remaining legal questions have been resolved.

### Modified-library rebuild experiment (2026-12-08)

A disposable Git source export of checkpoint e6fde8a was built using existing local Gradle dependencies and copied custom mapping/Fabric metadata caches. Changing a harmless error-message literal in the Embeddium-derived SodiumClientMod source and rerunning the combined `reobfJar` succeeded; `javap -v` verified the changed literal in the generated class. The modified binary was not placed in the release outputs. See genesis-recovery.md for exact hashes and the differing clean-export build. This demonstrates that this particular combined build can incorporate a local library source modification under the tested cached environment. Recipient-ready corresponding-source completeness, dependency access, notices, licensing terms and actual legal obligations remain unresolved; no distribution clearance follows.
