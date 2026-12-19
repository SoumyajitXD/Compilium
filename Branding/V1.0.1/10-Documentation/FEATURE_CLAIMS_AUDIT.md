# Feature claims audit

Audit boundary. The source and release documents available for verification describe the stable V1.0.0 project. CurseForge lists V1.0.1 Beta3 and identifies its artifact as dev.4, with no changelog. A final V1.0.1 commit, signed-off release notes or testable final binary were unavailable. The V1.0.1 caption identifies the planned campaign. Feature cards use established project capabilities and should be checked against the final selected build before publication.

| Claim | Evidence and status | Artwork treatment |
|---|---|---|
| Forge, Minecraft Java 1.20.1, client-side | Public mod listing, README and build properties agree | Used as platform targeting |
| Embeddium-derived integrated renderer | README, source README and stable release changelog | Integrated rendering card |
| Adaptive optimization and configurable FPS target | Stable changelog describes opt-in CAIE, profiles, explicit action authorization and configured FPS target. Public source uses an adaptive-enabled check and authorization gate | Card qualifies changes with enabled controls. No automatic or guaranteed FPS claim |
| Movement-aware observation and feedback-based policy selection | Stable changelog and README attribute local context and policy selection to the engine. A developer development checkpoint reports offline lifecycle and FPS-target regressions for an earlier candidate | General context and feedback descriptions used. No claim about final thresholds, warm-up or suspension timing |
| Learning persistence | Stable changelog describes optional local persistence. Public client source branches on persistLearning | Omitted from artwork. Final defaults and migration behavior unverified |
| Local optimization | Public README and source place adaptive decisions in the client. Stable changelog describes local operation | Local decision-making card. No cloud inference, LLM or generative-AI claims |
| Rendering and runtime optimization | README and public description describe rendering, visibility and particles | Uses purpose-based wording, with no uplift estimate |
| Entity rendering, block entities and animation | Stable documentation identifies entity distance policies and shader-sensitive block-entity gating. Final animation settings and exact action eligibility were not established | Specific switches, ranges and defaults are omitted |
| Performance HUD and profiles | Stable changelog documents configurable profiles, HUD modes, FPS and frame time | General visibility into FPS and frame time. No mode-to-metric mapping |
| 1% and 0.1% lows, P95 and P99 | Final availability and exact display or sampler behavior unverified | No stats, labels or values for these metrics |
| Optional Oculus | Public README explicitly treats Oculus as optional and shader compatibility as variable. Stable changelog documents shader-specific gating | Card states Forge and client scope. No Oculus badge or blanket shader claim |
| Experimental or planned behavior | Development checkpoints and beta records cannot establish final inclusion | Excluded |
| FPS uplift, latency or frame-pacing gains | No controlled final-build marketing evidence was verified | No quantitative artwork and no synthetic-to-gameplay extrapolation |

## Source trail

- [Repository README](https://github.com/SoumyajitXD/Compilium/blob/Forge1.20.1/README.md)
- [Source README](https://github.com/SoumyajitXD/Compilium/blob/Forge1.20.1/Compilium/README.md)
- [Stable changelog](https://github.com/SoumyajitXD/Compilium/blob/Forge1.20.1/Releases/V1.0.0/CHANGELOG.md), blob 3dd4d2b557a63a2d108d6a8e65809245daff4884
- [Public client source](https://github.com/SoumyajitXD/Compilium/blob/Forge1.20.1/Compilium/src/main/java/com/soumyajit/compilium/client/CompiliumClient.java), blob 23769530d845c4a67fe8e67008328ee56931d049
- [V1.0.1 Beta3 record](https://www.curseforge.com/minecraft/mc-mods/compilium/files/10378936) and [public file list](https://www.curseforge.com/minecraft/mc-mods/compilium/files/all)
- Developer-supplied development checkpoint in CompiliumDEV.md, lines 1–15. Used only to corroborate development context. Local Windows paths and test results are excluded from the public kit.
