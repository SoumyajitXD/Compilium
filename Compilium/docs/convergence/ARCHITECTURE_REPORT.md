# Architecture report

The production build remains genesis-renderer, using the existing Embeddium-derived renderer and its Forge compatibility IDs. The separate root standalone build and neutral recorder remain regression-only.

```mermaid
flowchart TD
    Mixins["Forge / Mixin discovery"] --> Gate["UpstreamMixinPlugin"]
    Gate --> Policy["Immutable startup feature policy"]
    Policy --> IF["ImmediatelyFast client mixins"]
    Policy --> FC["FerriteCore common + client mixins"]
    Policy --> MF["ModernFix common + client mixins"]
    Forge["Forge mod construction"] --> C["Compilium common entry point"]
    Forge --> R["Embeddium compatibility entry point"]
    C --> Side["DistExecutor CLIENT"]
    R --> ClientRenderer["DistExecutor CLIENT"]
    Side --> UI["CompiliumClientBootstrap"]
    UI --> Existing["CAIE, client config, HUD, reload, keys"]
    ClientRenderer --> Renderer["SodiumClientMod"]
    FC --> Integrated["Shared local Minecraft code"]
    MF --> Integrated
```

## Shared ownership

- The new CompiliumClientBootstrap owns client config initialization, reload listeners, GUI overlay and key mappings. Compilium common entry point has no signatures involving client events.
- RendererMod owns the renderer compatibility mod entrypoint and defers SodiumClientMod initialization. SodiumMixinPlugin returns before renderer configuration and prelaunch when physical distribution is dedicated server. Original renderer and compatibility hooks retain their behavior on physical clients.
- UpstreamMixinPlugin snapshots preferences and detected standalone IDs at Mixin selection. Feature groups are enabled atomically. No new upstream mod entrypoints, services, mandatory network channels or registries were added.
- Early Mixin configuration uses a restart-specific file because the existing Forge client TOML is initialized after early transformations. Client settings and CAIE govern existing runtime features. The early gate is never a CAIE action.
- Existing Minimal and Detailed HUD remain intact. The Advanced optimization row reports selected upstream groups when the existing optimization diagnostics option is enabled.

## Source layout

- `src/compilium/java/com/soumyajit/compilium/upstream/immediatelyfast`
- `src/compilium/java/com/soumyajit/compilium/ferritecore`
- `src/main/java/com/soumyajit/compilium/upstream/modernfix`
- `src/compilium/java/com/soumyajit/compilium/mixin/UpstreamFeaturePolicy.java` and `UpstreamMixinPlugin.java`
- Three isolated Mixin JSONs share the existing generated refmap. The JAR includes component license resources.

Remaining architecture work includes upstream parity, broader early-load lifecycle, configuration import and GUI representation of restart settings. Common feature code does not introduce a server adaptive engine or simulation tuning.
