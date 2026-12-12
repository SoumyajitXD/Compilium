# Production mixin audit — dev.12

Static verification (`verifyProductionMixinTargets`) validates all **15** configured client mixins (adding `EntityRenderDispatcherDistanceMixin` targeting `EntityRenderDispatcher.shouldRender` / `m_114397_` at `RETURN`) across **63** bytecode/refmap checks against `forge-1.20.1-47.4.29-srg.jar`.

Nine isolated in-memory malformed fixtures are rejected for their expected reasons:
1. `missing-target`
2. `invalid-accessor`
3. `missing-refmap`
4. `bad-descriptor`
5. `bad-callback`
6. `bad-field-mapping`
7. `missing-invocation`
8. `bad-ordinal`
9. `optional-activation` (validates `CompiliumMixinPlugin` implements `IMixinConfigPlugin`, detects `entityculling`, and retains conditional true/false `shouldApplyMixin` paths)

Static verification is explicitly distinguished from live Forge/Mixin 0.8.5 runtime transformation. Live mixin application requires manual launch verification. Optional diagnostic flags documented for manual troubleshooting (never enabled permanently in production):
- `-Dmixin.debug.countInjections=true`
- `-Dmixin.dumpTargetOnFailure=true`
- `-Dmixin.debug.export=true`
