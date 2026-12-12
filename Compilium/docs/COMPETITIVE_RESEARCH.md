# Competitive research

The local Sodium Extras and Chloride trees are read-only behavioral research. Compilium does not reuse their source, resources, settings text, configuration shapes, or renderer code.

| Capability | Sodium Extras | Chloride | Current Compilium | Compilium target | Priority |
|---|---|---|---|---|---|
| Entity rendering | Broad configurable distance rejection | Global selection/culling variants | Vanilla-only dispatcher pre-check using the entity's own visibility predicate | Unknown/modded renderers remain visible; no changed distance rules | High |
| Block entities | Type-based distance rejection | Dispatcher cancellation plus replacement render modes | Vanilla-only default-range pre-dispatch gate | Preserve custom bounds and renderer ownership | High |
| Particle control | Not a central performance path | Particle reduction paths | Opt-in distant ambient admission under sustained pressure | Validate with particle-heavy A/B runs | High |
| Frame stability | FPS history/HUD | Mostly setting toggles | Bounded hysteretic pressure signal | Metrics and controlled benchmarks | High |
| Leaves | No core safe path identified | Neighbor leaf face removal | Deferred | Only after pack/mod/shader validation | Medium |
| Chest/bed rendering | No safe generic path | Static replacement models | Rejected | Renderer-specific parity research only | Low |
| Text/HUD | Optional overlay/shadow options | Shadow/UI switches | Diagnostics only | Explicit visual trade-offs only | Low |
| Reload and recipe GUIs | Convenience toggles | Fragile private GUI hooks | Deferred | Profile before considering behavior changes | Low |
| Compatibility | Embeddium internal hooks | Broad invasive mixins | Module-local overlap gates and fail-open types | Public exemptions and health reporting | High |
| Shader support | Not a safe performance claim | Fog/sky transforms | No shader transforms | Oculus smoke test before any render expansion | High |

Observed competitor risks informing Compilium: direct Embeddium internals, shared HEAD-cancel collision surfaces, global assumptions about modded renderers, unvalidated visual substitutions, and configuration values whose displayed units do not match distance math. Compilium keeps unknown content on vanilla/Forge paths.
