# Regression test report

Java 17.0.17, offline Gradle build and isolated JVM/GL fixtures. No Minecraft process, world, launcher or server was started.

| Suite | Count | Result |
|---|---:|---|
| Recovered integrated baseline | 412 | Pass, exact baseline JAR SHA-256 reproduced |
| Final integrated Compilium/renderer JUnit | 426 | Pass |
| Standalone root Java JUnit | 212 | Pass |
| Neutral recorder | 10 | Pass (run as root subproject) |
| Python root-script suite | 6 | Pass |
| Python nested suite | 20 | Pass |
| Existing isolated OpenGL laboratory | 17 | Pass |
| New IF dynamic buffer GL fixture | 12 uploads with full buffer readback | Pass |
| Root static production mixin verifier | 15 mixins / 63 checks | Pass |
| Root negative static fixtures | 9 | Correct rejection |

## New integrated regression coverage

- 4 ImmediatelyFast policy cases cover immutable font lookup, rename/fallback, buffer capacity and GPU support. Independent 47.4.29 compile and target inspection passed. The isolated hidden-context OpenGL fixture used production BufferUploadPolicy on Intel UHD Graphics 730, verified 12 uploads across VBO and IBO, retained capacity, exact byte content, growth, static and unsupported fallbacks, zero-size behavior, independence and cleanup with GL_NO_ERROR.
- 3 FerriteCore helper tests cover distinct/equal values, canonical identity, concurrency and preservation of model list content. Java 17 compile against Forge 47.4.29 passed.
- 2 ModernFix registry helper cases cover sparse insertion, logical-size correctness and preserving values as capacity grows. All eight selected target signatures and relevant callsites were checked against mapped Forge 47.3.0 and 47.4.29.
- 4 initial shared feature policy tests cover physical-side restriction, standalone precedence, atomic group disable and shader/experimental restriction.
- 1 common class-linkage test uses a denied-client class loader on six selected common entry and plugin classes. It verifies static class initialization and declared-member linkage, rather than running actual Forge constructors or gameplay.

The existing 412 tests include the 74 FPS CAIE pacing scenario, font-width invalidation, HUD, renderer and configuration regression coverage. Comparison of rebuilt JARs verified all 76 CAIE classes byte-identical to the recovered baseline and preserved logo assets and dimensions. The new Advanced HUD optimization line is supplied through the existing diagnostics cadence.

Raw evidence resides under C:/MinecraftJavaMods/Compilium/development/V1.1.0-dev.1, including baseline-integrated-retry.log, integration-build-*.log, source/genesis-renderer/build/test-results/test, root-regression.log, Python logs, opengl-regression.log and component evidence. Existing compiler warnings concern inherited deprecation/unchecked code. A clean build initially lacked the pinned official mappings cache; the original pinned file was copied only into isolated build-cache paths and verified. An engineering clean rebuild also encountered a temporary open-file lock, retried successfully.

## Limits

Offline fixtures and source/symbol inspection cannot prove actual Mixin transformation application, complete dedicated-server classloader isolation, Forge handshake, real registries, modded world correctness, resource reloads in the game or game rendering. The 47.4.32 mapped artifact was unavailable locally. All such behavior remains pending. Additional transformed validation and unintegrated upstream features block offline qualification.
