# Compilium V1.0.0 — Release Notes

**Compilium V1.0.0** is the initial public release of Compilium for **Minecraft 1.20.1 (Forge, Java 17, Client-side)**.

## Artifact

- **File**: `compilium-1.0.0.jar` (`2,495,502` bytes)
- **SHA-256**: `c20c4729c111910285a27e5bb9c89eff217c6a04e4eab97877cc59d929edff23`
- **Equivalence**: Byte-for-byte identical to developer-tested `compilium-1.0.0-rc.2.jar`
- **Internal Mod Version**: `compilium` `1.0.0` (`embeddium` `0.3.31+mc1.20.1`, `rubidium` `0.7.1`)

## Key Capabilities

- **Integrated Embeddium-Derived Renderer**: No separate Embeddium or Rubidium JAR is needed (and standalone copies must be removed).
- **Local Adaptive Engine (Opt-In, Off by Default)**: Local rule/learning-based adaptive controller that adjusts selected rendering/performance options toward a target FPS using user-authorized actions. Does not use generative AI or external cloud AI services.
- **Performance HUD & Diagnostics**: `Off`, `Minimal`, `Standard`, and `Advanced` overlays plus F3 renderer/adaptive/shader status.
- **Graphics Extras & Safe Config**: Borderless fullscreen, zoom, True Darkness, entity/block-entity distance controls, and transactional `config/compilium-settings.dat` storage with `.bak` recovery.

## Compatibility

- **Required**: Minecraft `1.20.1`, Forge `[47,)` (`47.4.29` tested), Java `17`
- **Environment**: Client-side only (`side="CLIENT"`, `displayTest="IGNORE_ALL_VERSION"`)
- **Optional**: Oculus `(1.6.15,)` (`1.8.0` tested)
- **Incompatible**: Standalone `embeddium`, `rubidium`, `sodiumextras`, `chloride`, `textrues_embeddium_options`

## CurseForge Upload Metadata

- **Display Name**: `Compilium V1.0.0 for Forge 1.20.1`
- **Filename**: `compilium-1.0.0.jar`
- **Minecraft Version**: `1.20.1`
- **Modloader**: `Forge`
- **Java Version**: `17`
- **Environment**: `Client`
- **Release Type**: `Release` (publish alongside corresponding source on GitHub)
