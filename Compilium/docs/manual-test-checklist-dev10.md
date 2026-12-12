# Manual test checklist — dev.10

Use a disposable world and back up existing configurations. Record Java, Forge, Embeddium, mod and shader versions, JAR SHA-256, settings, logs and screenshots for failures. Do not treat a clean startup as performance proof.

1. Start with Forge 47.4.29 and Embeddium 0.3.31; verify the exact dev.10 artifact loads and reaches a world. Repeat the dev.8 font startup path and resource/language reload.
2. Check settings navigation at several GUI scales; reset and restart, verifying both new distance controls default to unchanged visuals. Test entity scale and block-entity cap individually, including players and modded renderers, and restore defaults.
3. Test Oculus absent, installed with shaders off, enabled, disabled again, and shader reload. Verify block-entity cap suspension/restoration, adaptive rollback and no missing shadow-pass objects.
4. Test FerriteCore, ImmediatelyFast and ModernFix individually and together; inspect rendering, particles, fonts, reloads, world/dimension changes and shutdown. Record optional mod versions.
5. Enable adaptive controls only with explicit permission. Change manual distance settings during a trial and confirm rollback and user settings survive; test learning reset. Inspect diagnostics for effective values and version.
6. Collect controlled, repeatable A/A and A/B measurements using `BENCHMARK_METHODOLOGY.md`, with identical world, route, settings and mod artifacts. Report failures and negative results too.
