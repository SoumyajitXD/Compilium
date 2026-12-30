# Compatibility matrix

| Combination | Engineering decision | Evidence / status |
|---|---|---|
| Minecraft 1.20.1 / Java 17 | Baseline target | Clean Java 17 compilation/reobfuscation and offline suites |
| Forge 47.3.0 | Production build baseline | Two matching clean integrated builds |
| Forge 47.4.29 | Verify selected upstream target declarations | Verified mapped target signatures/selected callsites; existing root regression build targets 47.4.29. Full combined loader run pending |
| Forge 47.4.32 | Required later validation | Mapped artifact not available in inspected cache; pending |
| Standalone ImmediatelyFast | Integrated IF disabled early | Startup policy tests; mixed loader run pending |
| Standalone FerriteCore | Integrated FC disabled early | Startup policy tests; mixed loader run pending |
| Standalone ModernFix | Integrated MF disabled early | Startup policy tests. Its detection of absent standalone FerriteCore may select a fallback StateHolder optimization. The currently integrated FC slice does not transform StateHolder. |
| Separate Embeddium / Rubidium | Preserve baseline integrated compatibility IDs; duplicate mod IDs unsupported | Existing metadata, loader rejection to be tested manually |
| Oculus / Iris | IF dynamic upload disabled before application; existing shader restrictions retained | Policy fixture, immediate-mode visual/shader test pending |
| Entity Model Features / Entity Texture Features / EnhancedVisuals | Keep baseline restrictions; new IF subset avoids entity/HUD batching | No direct newly integrated target overlaps observed; actual interoperability pending |
| Extras / Chloride and existing renderer conflicts | Preserve baseline restriction metadata and checks | Existing regression suites passed; runtime rejection pending |
| Integrated server / dedicated server | Common upstream optimizations selected independent of client UI, no new custom network channels | Class-linkage and policy fixtures only; manual handshake and lifecycle pending |

The three optimization projects are not exposed as separate Forge mod IDs or public API substitutes. Mods with explicit dependencies on them must use a legitimate compatible standalone installation or be adapted by their maintainers. The standalone overlap policy guards Compilium's integrated feature selection. It cannot force arbitrary third-party code to use a particular optional path.

Deferred features, experimental overrides and untested combinations require further review before qualification.
