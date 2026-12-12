# Manual runtime checklist

Use a disposable instance and world, Java 17, Minecraft 1.20.1, Forge and Embeddium 0.3.31. Install exactly one verified Compilium JAR; retain its SHA-256. Back up config and existing logs.

1. Launch with Forge and Embeddium; confirm startup and open Compilium settings.
2. Load a world, inspect the overlay and toggle one feature at a time; respect restart notices.
3. Test world change, resource reload, settings rollback and clean shutdown.
4. Repeat with each supplied compatibility mod individually; then the combined supported stack. Test Oculus both with shader disabled and with an actual shader active, including activation/deactivation and reload.
5. Exercise adaptive modes and verify that any quality change is disclosed and restored when disabled. Note frame-time stability without treating observations as a controlled benchmark.
6. Capture `logs/latest.log`, any matching `crash-reports` file, the Compilium config and diagnostic export if available. Record exact JAR names/hashes, shader pack, steps and settings; redact private information before sharing. Preserve original files.

Do not claim compatibility, crash resolution or performance gains until the corresponding scenario succeeds and evidence is reviewed.
