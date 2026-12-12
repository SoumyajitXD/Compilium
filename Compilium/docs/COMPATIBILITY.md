# Compatibility matrix

| Mod | Status | Compilium policy |
| --- | --- | --- |
| Embeddium 0.3.31 (Forge 1.20.1) | Required; startup verified in Forge userdev | Metadata requires it on the client; Compilium does not call, transform, or bundle its internals. Userdev runs remap third-party SRG Mixin reference maps through ForgeGradle's generated mapping file; this is a development launch setting, not an Embeddium modification. |
| Sodium (Fabric) | Planned required | No Fabric implementation exists yet. |
| Chloride | No current hook overlap | Compilium has no particle-admission or dispatcher path. A future candidate requires a fresh compatibility review. |
| Sodium Extra | Future Fabric overlap | No Forge action; untested. |
| Oculus 1.8.0 | Not yet validated | No current Compilium shader/render hook exists. Exact production-JAR shader-on rendered-world validation remains required before any future render optimization is claimed compatible. |
| Other performance mods | Unknown | Never block by category; investigate a demonstrated hook or state conflict. |

The entity, block-entity, and particle experiments were removed after measured
regressions or insufficient evidence. They have no production configuration,
compatibility flags, or code path. A future optimization must establish its
own compatibility contract from the actual affected surface.
