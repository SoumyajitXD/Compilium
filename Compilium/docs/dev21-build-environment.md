# Dev.21 offline build environment

Use a JDK 17 installation for both the Gradle JVM and Java compilation. In IntelliJ IDEA, select JDK 17 under Gradle JVM for each imported Gradle project; do not change the IDE's own runtime. The root project declares the Java 17 toolchain and `--release 17`; the integrated renderer is a separate Gradle project. No machine-specific JDK path is committed. Gradle 8.8 is used by the root wrapper, Gradle 8.10 by the integrated renderer wrapper, and the root uses ForgeGradle 6.0.54. A toolchain declaration alone does not choose the JVM which runs Gradle.

In PowerShell 7, set `JAVA_HOME` to your installed JDK 17 directory and put its `bin` directory first in `PATH` for that session. From the canonical project directory, the offline validation commands are:

```powershell
.\gradlew.bat --offline --no-daemon build verifyProductionJar
Push-Location genesis-renderer
.\gradlew.bat --offline --no-daemon test reobfJar
Pop-Location
```

Offline builds require previously cached Gradle distributions, dependencies, and Minecraft/Forge artifacts. The root and integrated renderer produce different artifacts; the integrated renderer artifact is the combined mod. These commands do not launch Minecraft.

The historical root tests extract sources from exact Git commit `a618453a3fd18108781291fecc580e4ba89eb006`. It was recovered from the existing local `Compilium-git-integration` repository into `refs/compilium/historical/dev10` in the canonical repository. The task remains mandatory in the root `test` and can also be invoked explicitly as `compileHistoricalDev10`; `runFourPolicyReplay` uses the same exact historical object. A source-only archive without this Git object cannot run that historical comparison until the object is restored. A missing object is a failure, not a passing comparison.

References: [Gradle 8.8 Java compatibility](https://docs.gradle.org/8.8/userguide/compatibility.html), [Gradle 8.8 toolchains](https://docs.gradle.org/8.8/userguide/toolchains.html), and [git-cat-file](https://git-scm.com/docs/git-cat-file).
