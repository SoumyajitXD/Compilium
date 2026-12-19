# Compilium 1.0.1-dev.4 • Operation Equilibrium

**DEV.4 OFFLINE QUALIFIED — READY FOR DEVELOPER MANUAL TESTING**

2026-12-16. The authoritative source is CompiliumForge1.20.1 under C:\MinecraftJavaMods\Compilium. The integrated distribution comes from genesis-renderer/build/libs after offline test and reobfJar with Temurin 17.0.17. The renderer builds against Forge 47.3.0 and declares Forge [47,). The root verification build targets 47.4.29 and is a separate artifact. Only the integrated renderer is exported. The developer's 47.4.29 environment remains the manual target.

|Gate|Observed result|
|---|---|
|Root and renderer|212 + 406 passed, zero skips|
|Python|31 passed and 3 subtests passed|
|Static compatibility|96 classes and 110 members resolved, zero broken audited contracts|
|OpenGL|17 fixtures passed, hidden Intel GL 3.3|
|Replay|Nine scenarios, no Dev.4 oscillation trips or monitored violations|
|Artifact|1,186 unique entries, 870 outer classes, CRC verified, maximum class major 61 including nested classes|
|Version|Manifest and parsed mods.toml agree on 1.0.1-dev.4, renderer 0.3.31+mc1.20.1|
|Distribution|Both mixin configs, plugins, listed classes and shared refmap present. No test or benchmark payload detected.|

The sole nested dependency is mixinextras-forge-0.3.5.jar with SHA-256 edf39b18f803e6201abc7a7c583dd0c9aebb1c638f4e64170505b4837fac8967. JarJar metadata declares [0.3.5,). COMPILIUM-LICENSE, COPYING, COPYING.LESSER and COMPILIUM-THIRD-PARTY-NOTICES.md match Dev.3 byte for byte. License declaration is Apache-2.0 AND LGPL-3.0-only.

The export goes to C:\MinecraftJavaMods\Compilium\development\V1.0.1-dev.4\compilium-1.0.1-dev.4.jar. Size 2,560,224 bytes. SHA-256 d39d08bd294a584c0f160db4c5a8c7cee4a43d9e74a2644958629f5c9de3110e. The 2,555,610-byte Dev.3 reference matched 109364bea117403c4cab59ec220371cae4495abe51f55c500fd8543279453bdf before and after development.

No game, server, launcher, gameplay automation, publication or user installation was performed. Compilation emitted deprecation and unchecked-operation warnings. Actual mixin application, same-state pipeline signals, UI fit, cloud uniforms, classification accuracy on real scenes and FPS remain manual gates. No release approval is implied. See REGRESSION_TEST_REPORT.md and PERFORMANCE_BENCHMARK_REPORT.md for limitations and distributions.
