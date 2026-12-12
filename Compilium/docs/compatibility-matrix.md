## dev.12 update

`FeatureCompatibilityRegistry` now covers all 21 production features as the single source of truth for configured state, effective state, dependency requirements, compatibility restrictions, shader restrictions, quality classification, adaptive eligibility, disable reasons, and restart requirements. `CompiliumClient` consumes registry effective states for every runtime optimization, manual control, and adaptive action, and surfaces live compatibility statuses in the Compatibility dashboard panel.

`ModCompatibility` now includes version parsing and supported-range validation for Embeddium (`[0.3.31,0.4)`), Oculus (`[1.8.0,)`), FerriteCore (`[6.0.0,)`), ImmediatelyFast (`[1.5.0,)`), ModernFix (`[5.28.0,)`), Sodium Extras (`[1.0.6,)` covering internal `1.0.6` / distribution `1.0.7`), and Chloride (`[2.0.0,)`), while keeping optional dependency lookups reflection-isolated (`IrisApi`). Automated compatibility tests verify dependency absence, presence, unsupported versions, missing APIs, shader-state transitions, and unknown shader state. The only logs in `CompiliumLogs` remain the historical dev.8 `StringSplitterMixin` crash; no dev.11 or dev.12 runtime compatibility is established yet.

## dev.11 update

The adaptive registry still covers eight families only. Persistent user locks now feed those eligibility decisions; loss of permission causes rollback on the next adaptive frame. This is not a centralized registry for every production feature, and optional-version/API combinations and transitions have not been fully exercised. The only logs in the supplied folder identify dev.8, not dev.10 or dev.11. No runtime compatibility is established.

# Compatibility qualification matrix — recovered dev.8

This is a static review and a test plan, not a runtime compatibility certification. No game client, world or shader pack was launched for this review. In particular, declared Minecraft version ranges are not proof that transformations compose correctly. Re-run the matrix with the actual production JAR and exact mod versions, recording startup, world load, settings, reload, shutdown and any crash logs.

## Supplied references and provenance

The supplied paths in `CompiliumForge1.20.1/{CompatibleMods,DependencyMod,SimilarMods}` are exploded artifact directories, not source repositories or JAR files. Metadata and manifest were read without modifying them. Their contents are not packaged by this project. License labels below are artifact metadata, not legal advice or a complete transitive dependency license audit. No implementation code was copied; Chloride's custom license has restrictions, so this review did not inspect or reuse its implementation internals.

| Artifact | Declared metadata | Minecraft range in metadata | Declared license | Qualification |
|---|---|---|---|---|
| Embeddium | `embeddium` 0.3.31+mc1.20.1 | Version identifies 1.20.1; Forge metadata has no Minecraft dependency entry | LGPL-3.0-only | Required; Compilium declares [0.3.31,0.4). Static only. |
| Oculus | `oculus` 1.8.0; optional Embeddium >=0.3.1 | [1.20.1] | LGPL-3.0-only | Shader state uses optional reflected Iris API; no runtime qualification. |
| FerriteCore | `ferritecore` manifest 6.0.1 | [1.20,1.21) | MIT | Memory optimizations; static only. |
| ImmediatelyFast | `immediatelyfast` 1.5.5+1.20.4 | [1.20,1.20.4] inclusive | LGPL-3.0-or-later | Filename alone is misleading: declared range includes 1.20.1. Runtime still unqualified. |
| ModernFix | `modernfix` 5.28.9+mc1.20.1 | [1.20,1.21) | GNU LGPL 3.0 | Static only; language/resource and rendering paths merit reload tests. |
| Chloride | `chloride` 2.0.1 | [1.20.1,1.20.2) | DPS-NC-1.0.1 | Requires Forge >=47.4.0 and Embeddium >=0.3.31; coexistence unqualified. |
| Sodium Extras | Distribution **1.0.7**, `sodiumextras` **1.0.6** in mods.toml | [1.20.1] | LGPL | The official [Modrinth Forge 1.0.7 release](https://modrinth.com/mod/sodium-extras/version/VNFB2Vgv) has SHA-1 `7603f44bc4750774fbbdc07a3153c391650fcf3d` and itself declares 1.0.6 internally. All 63 files in that official JAR match the supplied exploded directory byte-for-byte. The discrepancy is stale embedded metadata, not evidence of the wrong supplied distribution. Runtime coexistence remains unqualified. |

Chloride metadata itself declares several incompatible peers, including `smoothskies`, `cwb`, `embeddiumextras`, `embeddiumplus`, `embeddium_extra`, `rubidium_extra`, and `sodiumextra` (a different mod ID from `sodiumextras`). Respect its dependency checks. This observation does not establish Compilium coexistence.

## Feature boundaries

Dev.10 adds a small `AdaptiveFeatureRegistry` for the eight adaptive action families and routes the existing shader gates through its stable identifiers. Its status calculation distinguishes configured permission, a caller-supplied protected state, quality policy, runtime prerequisites and shader restrictions. It is not yet a complete registry of all Compilium optimizations: runtime protected-setting persistence and a user interface are not wired to this status calculation, and optional-mod version/capability combinations still require integration and runtime qualification. Existing per-action opt-ins continue to control actual actions. Registry metadata alone is not proof that an optional API is available.

Startup mixin selection and runtime action eligibility are separate. The mixin plugin checks physical client and suppresses `EntityRendererCullingMixin` when `entityculling` is present; detection of other mods alone does not establish target-level compatibility. The Forge metadata requires Embeddium, and optional Iris API access uses reflection rather than a direct optional-class reference. Mixin application requires restart; user settings and adaptive action eligibility have separate lifecycle rules. No global Oculus disable exists: the adaptive particle budget and entity distance gates remain eligible, while cloud, section, block-entity distance, entity shadows and texture animation throttling are gated when shaders are active or shader state is unknown. A gate being eligible does not mean an action is enabled or that it has been proven safe. A detected shader-state transition clears temporary adaptive actions and restarts warmup, preventing observations across the transition from being combined; unrestricted actions can become eligible again afterward. This transition handling has not been runtime qualified. Other culling, zoom, fullscreen, dynamic-lighting and settings extensions remain unqualified; do not infer detection from this list.

Sodium Extras and Chloride overlaps have not been fully inventoried or tested. Coexistence with either must be treated as unknown, and users should avoid enabling overlapping controls until independently qualified. No other mod's settings should be changed automatically.

## Runtime qualification cases

Every row below is **not run**. Use Minecraft 1.20.1, Java 17, the applicable Forge version, Embeddium 0.3.31 and the exact candidate production JAR. Do not count a successful build as a pass. Compare against the same scene with Compilium disabled and inspect the logs for mixin failures and incorrect rendering.

| Case | Static evidence / risk | Required manual evidence | Result |
|---|---|---|---|
| Forge + Embeddium | Required dependency range is declared | Startup, settings, world, toggles, reload, shutdown | Not run |
| + Oculus | Optional reflection, shader lifecycle and mixin interactions | Repeat with shaders off, then on; transition both ways and reload | Not run |
| + FerriteCore | Metadata supports 1.20.1; potential shared block/model paths | Load/reload representative world and compare visual results | Not run |
| + ImmediatelyFast | Metadata range includes 1.20.1; rendering hooks may interact | GUI, entity and particle scenes and reload | Not run |
| + ModernFix | Metadata supports 1.20.1; resources/language can overlap | Resource/language reload and rendering comparison | Not run |
| + all supplied compatible mods | Composition is not demonstrated by individual metadata | Full startup/world/reload/shutdown and inspect logs | Not run |
| Combined, shaders disabled | Oculus present differs from Oculus absent | Full combined run and shader disable transition | Not run |
| Combined, shaders enabled | Shader packs may replace passes and affect visual behavior | At least one named shader pack, transitions and visual comparison | Not run |
| + Sodium Extras | Release artifact identity established; embedded version is stale and settings/mixin overlap remains unresolved | Isolated coexistence trial | Not run |
| + Chloride | Restricted license; controls and mixin overlap unresolved | Separate isolated coexistence trial; record Forge dependency failures | Not run |

For every runtime case record exact mod JAR hashes and versions, Forge and Java versions, shader pack and settings, logs, results and reproduction steps. A rendering difference or startup failure blocks a pass until understood.
