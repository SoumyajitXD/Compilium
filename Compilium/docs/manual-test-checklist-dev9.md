# Manual test checklist: dev.9 experimental candidate

Use a disposable instance and world, Java 17, Minecraft 1.20.1, Forge 47.4.29 and Embeddium 0.3.31. Record the exact Compilium JAR hash and all mod versions; retain logs. Do not install multiple Compilium JARs.

1. Start with Forge and Embeddium, reach the main menu, open settings, and inspect the log for mixin errors. The previous crash occurred during font initialization.
2. Load a disposable world; check text, formatted Unicode, custom fonts and the main menu. Reload resources and change language/fonts; verify text widths and rendering.
3. Exercise individual settings and reload, change dimension, leave and re-enter the world, then shut down cleanly.
4. Repeat with Oculus shaders off and on, including transitions both ways while adaptive texture animation and other permitted actions are active. Check that restricted actions roll back and unrelated features remain available.
5. Exercise adaptation disabled, monitoring only and each explicitly permitted profile/action; inspect reasons and confirm protected settings are unchanged. Reset learning and verify behavior across restart.
6. Test FerriteCore, ModernFix and ImmediatelyFast individually and together; verify optional mods absent as well. Record exact artifact versions and any visual differences.

A successful startup alone does not qualify mixin combinations, performance or release readiness. Preserve logs and report the actual artifact hash and results.
