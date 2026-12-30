# Manual client test plan

**Future candidate only.** This is a plan for the user once offline gates permit an installable candidate. Preserve existing instances and use throwaway test profiles/worlds. Do not replace the verified V1.0.3-dev.1 release. Record exact JAR hash, Forge version, Java version, JVM flags, graphics settings, mod list, logs and observations. Run on Forge 47.4.29 and 47.4.32 separately.

## Startup and interoperability

1. Start a fresh client-only test profile with the candidate and its ordinary dependencies, without the standalone three mods.
2. Check renderer and startup selection logs, all mixin requirements, boot timing, resource reload and exit. Confirm CAIE settings migrate from a copy of existing config.
3. Inspect options screen, keyboard bindings, Minimal/Detailed/Advanced HUD modes and branding. Advanced status should report selected groups; Minimal remains one FPS line.
4. Join an otherwise compatible server with no Compilium, then a server with the same qualified candidate. Verify handshake and gameplay.

## Rendering and lifecycle

5. Test default/uniform fonts, styled Unicode, missing fonts, language changes and multiple resource reload cycles; compare wrapping, glyph positions, width caching, item text and HUD ordering with baseline.
6. Check dynamic geometry and index-buffer rendering through chunk changes, entity animations, particles, GUI inventory and world switching. Test transparent layers, resource-pack textures and shader on/off with Oculus. Check shader-guard selection logs.
7. Exercise maps, signs, modded models, EMF/ETF and EnhancedVisuals when installed. Compare visuals to baseline. Confirm renderer compatibility restrictions continue to work.
8. Test model and skin/resource reloads, dimension changes and disconnect/rejoin. Check for stale model or texture data and errors.
9. Exercise CAIE at 74 FPS target, lower FPS, loading transitions, pauses, shader toggles, suspension, learning, warm-up and reversible actions.

## Coexistence and performance

10. Repeat with each standalone optimization mod individually, then a supported combined profile. Confirm the corresponding integrated module is disabled before transforms; no false standalone identity.
11. Test duplicate Embeddium/Rubidium and known incompatible Extras only in disposable profiles. Confirm deterministic early failure with actionable loader evidence.
12. Use matched baseline and candidate workload, JVM flags, render/simulation distance, frame cap, elapsed time and hardware. Collect multiple comparable samples (frame-time median/p95/p99, FPS, JVM heap and GC, crashes and visual correctness). A/B test both orderings. Preserve logs and captures.
13. Stop if visual corruption, mixin failure, resource leak or correctness regression occurs. A failing case should identify its feature group and reproduction. Do not accept performance gains accompanied by correctness loss.
