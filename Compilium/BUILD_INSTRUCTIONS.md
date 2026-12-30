# Build & Recombination Instructions — Compilium V1.1.0 ("Operation Singularity")

These instructions allow any recipient of `compilium-1.1.0.jar` to rebuild the combined mod JAR or modify and recombine the `LGPL-3.0-only` Embeddium-derived renderer (`genesis-renderer/`) with Compilium (`Apache-2.0`) under LGPL-3.0 Section 4.

## Prerequisites

- **Java 17 (JDK 17)** (e.g., Eclipse Adoptium `17.0.17`; do not use JDK 21+ as `JAVA_HOME` for Gradle 8.8 / 8.10 and Forge 1.20.1).
- **Network access on first build** to acquire Gradle dependencies (Minecraft Forge, Fabric API metadata, Sponge Mixin, MixinExtras, and compile-time compat dependencies) and Mojang's official `1.20.1` `client_mappings`.

## Official Mappings Acquisition & Integrity Verification

Restricted Microsoft-copyrighted Mojang `client_mappings` (`embeddium_mappings_1.20.1.txt`) are excluded from this source distribution.

During the first build, `DownloadOfficialMappingsTask` (`genesis-renderer/buildSrc`) automatically fetches Mojang's official `1.20.1` `client_mappings` from `https://launchermeta.mojang.com/mc/game/version_manifest_v2.json` into `$GRADLE_USER_HOME/caches/embeddium-mappings/` (or `genesis-renderer/.gradle/compilium-inputs/`) and verifies both:
- **SHA-1**: `6c48521eed01fe2e8ecdadbd5ae348415f3c47da`
- **Pinned SHA-256**: `67bfc33ef0c7103f002d6ac134f8eddd3d67e2ce45d266e83816d1a2e2c9b01d`

## Building the Production JAR

1. Extract `Compilium-1.1.0-source.zip` (or open `releases/V1.1.0/source`).
2. Ensure `JAVA_HOME` points to JDK 17.
3. Open a terminal in `genesis-renderer/` and run tests + production reobfuscated JAR generation:
   - **Windows (PowerShell)**:
     ```powershell
     .\gradlew.bat --no-daemon clean test reobfJar
     ```
   - **Linux / macOS**:
     ```bash
     ./gradlew --no-daemon clean test reobfJar
     ```
4. The resulting combined production JAR is written to:
   `genesis-renderer/build/libs/compilium-1.1.0.jar`
5. *(Optional)* Run the root Compilium test and verification suite from the `Compilium/` source directory:
   ```bash
   ./gradlew --no-daemon clean test build
   ```

## Modifying and Recombining the LGPL-Covered Renderer

To exercise LGPL-3.0 Section 4 modification and recombination rights:
1. Edit the Embeddium-derived renderer source files under `genesis-renderer/src/main/java/` (or `genesis-renderer/src/compat/`, `genesis-renderer/src/legacy/`).
2. Re-run `.\gradlew.bat --no-daemon test reobfJar` (or `./gradlew --no-daemon test reobfJar`) inside `genesis-renderer/` to compile, test, reobfuscate, and recombine the modified renderer with Compilium (`genesis-renderer/src/compilium/`).
3. Install the rebuilt `genesis-renderer/build/libs/compilium-1.1.0.jar` into your Minecraft `1.20.1` Forge client `mods/` directory.

## V1.1.0 integrated modules

The selected ImmediatelyFast and FerriteCore source is in `genesis-renderer/src/compilium/java/com/soumyajit/compilium/`. The adapted ModernFix source is in `genesis-renderer/src/main/java/com/soumyajit/compilium/upstream/modernfix/`. Recipients can modify these respective components and rebuild the combined archive with the same renderer build command. The build registers all three integrated Mixin configurations, shares the renderer refmap, and packages the component licenses.

The root build is a separate historical/regression-verification project. It does not generate the unified renderer artifact. Do not install it in a Minecraft instance. The root historical replay task requires the original verified commit a618453 or the retained historical source in the integrated renderer tree. Use the integrated build for normal source recombination.
