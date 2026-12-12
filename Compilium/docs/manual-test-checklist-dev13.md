# Dev.13 manual qualification — pending

The combined artifact is experimental and has not been shown to start. Keep a backup of the game instance and configuration. Do not install a separate Embeddium or another renderer replacement with this JAR. Use Minecraft 1.20.1 and Forge 47.3.0 initially; keep the existing Dev.12 JAR outside the mods folder.

1. Configuration A: install Compilium Dev.13 alone. Start the game and inspect the full log for duplicate mod IDs, Mixin failures, refmap warnings, missing classes and dependency errors. Check the main menu and Forge mod list.
2. Open video settings and Compilium's settings entry. Check every control against its actual setting and persistence after restart. Pending-change and apply/cancel behavior are not complete; record current behavior rather than assuming it is implemented.
3. Load a world. Inspect terrain, entities, block entities, animations, chunk loading and distant visibility. Visit another dimension and return, reload resources, and check logs. Exercise adaptive settings, target FPS, profiles, locks and diagnostics; confirm persistence and intended behavior.
4. Configuration B: use the same instance with a compatible Oculus version and Zepholume Shaders; no separate Embeddium. Check startup and video settings first, then repeat the world, entity, chunk, dimension and persistence checks with shaders disabled and enabled. Record exact Oculus and shader versions and their file hashes.
5. Record the Compilium JAR hash, Forge version, complete log, screenshots and reproduction steps for each issue. Compare performance only after both startup and rendering correctness pass, using identical scenes and settings.

No result in this checklist has been established by static analysis or automated game launch.

## Local environment and safe test procedure (2026-12-08)

The local Forge1.20.1 profile identifies Forge loader 47.4.29; the integration targets 47.3.0. The existing profile contains Dev.12, standalone Embeddium 0.3.31, Oculus 1.8.0 and Zepholume 1.1.0-dev.4. Do not modify that profile: duplicate it, use a fresh game directory and copy a disposable world or back up the original. Keep the original profile and its config untouched for an easy Dev.12 return. Remove standalone Embeddium and Dev.12 from the copied profile before installing a Dev.13 candidate. The experimental candidate is not yet approved as a revised qualification build; transaction semantics and other gates below remain incomplete.

For configuration A remove Oculus and shaders too. Check launch/main menu, Forge mod list for Compilium, Embeddium and Rubidium stub, video settings and navigation, settings apply/cancel/reset and persistence after restarting, world load and terrain, entities and block entities, moving and chunk updates, F3+T reload, dimension travel and return, and adaptive status. Explicitly observe whether opening the dashboard with pending video settings is blocked, and record the current dashboard immediate-save behavior; cancel is not implemented transactionally. Stop if startup fails and preserve the complete log.

For configuration B add Oculus 1.8.0 and Zepholume in the copied profile, leaving standalone Embeddium absent. Repeat A with shaders disabled; then enable the shader, repeat world and reload checks, disable it, and repeat. Static analysis is not evidence of successful runtime compatibility. Record JAR hashes, exact Forge and shader versions, settings, reproduction steps, screenshots and complete latest.log; retain recorder output if separately installed. Do not use test results from a failed or altered run as performance evidence.

For a later performance comparison use the same disposable world, camera/path, render distance, graphics and shader settings, warm-up, measurement length and hardware conditions across vanilla Forge, Forge plus Embeddium 0.3.31, that combination plus Dev.12, integrated Dev.13 with adaptive off, and integrated Dev.13 with adaptive on. Compare frame-time distributions as well as FPS. No gameplay performance claim is established.
