# Dev.13 compatibility evidence

No integrated Dev.13 artifact has been runtime tested. These rows distinguish declared metadata from verified operation; `NOT TESTED` applies to the combined Dev.13 binary in every row.

| Configuration | Declared contract / observed risk | Dev.13 status |
| --- | --- | --- |
| Forge 1.20.1, Compilium alone | Experimental JAR includes an Embeddium-derived renderer and declares all three containers. Forge discovery, initialization and rendering are unverified at runtime. | PARTIAL: static metadata and Maven version range checked; runtime NOT TESTED |
| Standalone Embeddium alongside combined JAR | Duplicate `embeddium` identity and competing renderer initialization are unsafe; require clear loader diagnostics. | NOT TESTED |
| Oculus 1.8.0 | Oculus declares optional Embeddium >=0.3.1; upstream Embeddium declares Oculus >1.6.15 if installed. Oculus mixins patch renderer and entity paths. Supplied Dev.12 logs show mixins disabled, without establishing failure. | NOT TESTED |
| Zepholume through Oculus | Shader pack, not established by these metadata as a tested configuration. | NOT TESTED |
| Chloride 2.0.1 | Requires Forge >=47.4 and Embeddium >=0.3.31; its declared exclusions and options modifications require exact-version testing. | NOT TESTED |
| FerriteCore 6.0.1 | Declares Forge >=46.0.1 and Minecraft 1.20 to before 1.21; model/state mixin interactions possible. | NOT TESTED |
| ImmediatelyFast 1.5.5+1.20.4 | Metadata includes Minecraft 1.20.1 in its declared range; immediate rendering and buffer paths may collide. | NOT TESTED |
| ModernFix 5.28.9 | Declares Minecraft 1.20 to before 1.21; broad lifecycle mixins require testing. | NOT TESTED |
| Sodium Extras folder 1.0.7 | Embedded metadata says 1.0.6; options and mixin interaction unknown. | NOT TESTED |
| Other renderer replacements, including Rubidium | The upstream snapshot itself advertises a Rubidium compatibility stub. A separate replacement may conflict; avoid asserting universal detection without testing. | NOT TESTED |

Test each candidate individually first, then combinations, with matching graphics and shader settings. Record exact JAR hashes, mod versions, logs, reproduction steps and screenshots; include world transitions, resource reload, settings screen and entity/block entity rendering. Never infer compatibility merely from successful dependency resolution.

## Experimental JAR: Forge metadata audit

The preserved experimental JAR `compilium-1.0.0-dev.13.jar` has three declared mod IDs: `compilium` version `1.0.0-dev.13`, `embeddium` version `0.3.32-beta.73-dirty+mc1.20.1`, and a `rubidium` compatibility stub at `0.7.1`. The production `META-INF/mods.toml` contains the resolved Embeddium version; the manifest does not provide an `Implementation-Version`. Source entrypoints are `genesis-renderer/src/compilium/java/com/soumyajit/compilium/Compilium.java`, `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/SodiumClientMod.java`, and `genesis-renderer/src/main/java/me/jellysquid/mods/sodium/client/RubidiumStub.java`. Forge loading of the three containers from one file remains untested.

Compilium declares Forge `[47,)`, Minecraft `[1.20.1,1.21)`, and Embeddium `[0.3.31,0.4)` on the client, with Compilium ordered after Embeddium. Embeddium declares optional Oculus `(1.6.15,)`, ordering before it, and an effectively incompatible TexTrue's Embeddium Options version gate. These declarations are contracts, not proof that a particular mod combination works. No separate Embeddium JAR is intended; a duplicate installation is unsupported and Forge's actual duplicate-ID diagnostic remains untested.

Offline range check: Maven `maven-artifact` 3.8.5 `VersionRange.createFromVersionSpec` and `DefaultArtifactVersion` reported `true` for the embedded `0.3.32-beta.73-dirty+mc1.20.1` and `0.3.31`, and `false` for `0.3.31-beta.1` and `0.4`, against `[0.3.31,0.4)`. This verifies Maven version semantics only; Forge metadata parsing and mod discovery were not executed in this check.

Compilium registers its client config and listeners on its mod bus. Embeddium's constructor registers its setup listener on its own mod bus and its config screen and sprite cache use client-only mod-bus subscribers; Rubidium's stub registers its display-test extension. Embeddium's `SodiumClientMod` initializes its configuration in a static field before its constructor checks the runtime distribution, and Compilium registers a client reload listener from its constructor. Dedicated-server classloading is therefore unqualified; the planned candidate is client-only.

`IncompatibleModManager.checkMods` always returns at `if (true || ...)` after its separate Lazurite warning, suppressing the listed Entity Culling and Sound Physics warnings. The same suppression exists in the upstream reference. It does not detect arbitrary competing renderers or provide a duplicate-Embeddium diagnostic. Do not simply remove the unconditional guard without validating the current upstream incompatibility list and translations; a safer targeted future change is an explicit, tested warning for a confirmed conflicting renderer when Forge reaches client setup, while relying on and documenting Forge's duplicate-ID failure when applicable. Neither diagnostic path has been runtime verified.