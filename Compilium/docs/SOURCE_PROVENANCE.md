# Source provenance

Compilium treats the two local reference mods as feature research, not as a source pool.
No third-party source, assets, metadata, mixin configuration, or compiled content has been retained in this project.

| Source | Feature examined | Version | License observed | Direct reuse permitted? | Reuse | Compilium approach |
| Chloride | Entity and block-entity distance dispatch | 1.8.1 | All Rights Reserved (`META-INF/mods.toml`) | No | No | Independent, conservative vanilla-only range policies plus cached immutable type classifications; unknown modded content is rendered. |
| Chloride | Particle pressure controls | 1.8.1 | All Rights Reserved (`META-INF/mods.toml`) | No | No | Conceptual research only. The independent particle-admission implementation was retired and removed pending saturation/Oculus evidence. |
| Minecraft / Forge 1.20.1 local mapped sources | Render-path trace | Mojang EULA / Forge LGPL-2.1 | No | No | Method-flow research only: `ParticleEngine`, `LightTexture`, `LevelRenderer`, `GameRenderer`, entity and block-entity dispatchers. No source copied. |
| FiniteReality/Embeddium | 0.3.31 render overlap audit | LGPL-3.0 (with separately noted MIT option UI portions) | No | No | Inspected packaged mixin inventory for entities, immediate buffers, particles, sky/clouds, and GL staging. Conceptual research only. |
| Asek3/Oculus | 1.20.1-new / 1.8.0 render overlap audit | LGPL-3.0 | No | No | Inspected level, particle, light texture, fog, GUI, and entity-context mixin paths. Conceptual research only. |
| RaphiMC/ImmediatelyFast | 1.20-line overlap audit | LGPL-3.0 | No | No | Inspected batching/buffer-upload and immediate-mode architecture. No code copied; Compilium has no active overlapping particle module. |
| tr7zw/EntityCulling | Voxel raymarching / entity occlusion audit | 1.6.x–1.7.x / 1.20.1 | Custom Protective License | No | No | Conceptual research only. It does not supply local performance measurements or establish a Compilium candidate. No code copied. |
| embeddedt/ModernFix | Dynamic resources, startup, capability caching audit | 5.19.x / 1.20.1 | LGPL-3.0 | No | No | Architectural research only. ModernFix owns dynamic resources, model baking, and capability caching. No code copied. |
| malte0811/FerriteCore | BlockState FastMap & model memory deduplication audit | 6.0.x / 1.20.1 | MIT | No | No | Architectural research only. Confirms memory data-structures are owned by FerriteCore. No code copied. |
| CaffeineMC/Lithium (Canary/Radium) | Spatial partitioning, entity ticking, collision audit | 0.11.x–0.12.x / 1.20.1 | LGPL-3.0 | No | No | Architectural research only. Server physics, entity AI, and spatial lookups are owned by Lithium family. No code copied. |
| Chloride | Fast blocks, language reload, UI integrations | 1.8.1 | All Rights Reserved (`META-INF/mods.toml`) | No | No | Concepts only; features are deferred unless an independent safe design is implemented. |
| Sodium Extras | Entity/block-entity distance and language features | 1.0.7 research copy (metadata reports 1.0.6) | LGPL reported in `META-INF/mods.toml`; exact per-file provenance unavailable in the extracted copy | Potentially, after per-file review | No | Independent implementations only; no LGPL-covered file was copied or adapted. Language-reload work is deferred. |

Consequently, `THIRD_PARTY_NOTICES.md` is intentionally absent: there is no retained third-party source component requiring a distribution notice. If future work retains an LGPL component, it must be isolated, keep original notices and license terms, state the upstream path/version and modifications, and add the required distribution materials before release.
