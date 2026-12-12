# Manual test checklist — dev.12

Experimental candidate only; runtime qualification must be performed manually by the developer. Record exact JAR SHA-256, Java 17 version, Forge 47.4.29, Embeddium 0.3.31, optional mod versions, and shader pack. Back up settings and use a disposable world.

Optional Mixin diagnostic JVM flags (do not enable permanently in normal play):
- `-Dmixin.debug.countInjections=true`
- `-Dmixin.dumpTargetOnFailure=true`
- `-Dmixin.debug.export=true`

1. **Startup & Mixin Application**: Launch Forge 47.4.29 + Embeddium 0.3.31 with `compilium-1.0.0-dev.12.jar`. Verify clean startup, font rendering, language/resource reload (`F3+T`), and shutdown; inspect `latest.log` for any Mixin apply warnings/errors.
2. **Entity Visibility & Categories**: With defaults (`1.00`), verify unchanged vanilla visibility. Test `entityScale`, `hostileEntityScale`, and category scales (`passive`, `ambient`, `projectile`, `item`, `misc`). Confirm bosses (`EnderDragon`, `WitherBoss`), players, multipart entities, vehicles/passengers, glowing entities, leashed mobs, large entities, and custom-rendered modded entities remain conservatively exempt.
3. **Interactive Exemptions & Block Entities**: Open *Rendering Controllers -> Edit Entity Exemptions...* and *Edit Block Entity Exemptions...*. Add valid `namespace:path` and `namespace:*` entries, test invalid syntax rejection, remove entries, and verify persistence across reload and restart. Verify block-entity cap preserves custom `shouldRender` overrides, off-screen renderers, and large/moving bounds.
4. **Compatibility Registry & Shader Transitions**: Open the *Compatibility* tab and confirm all 21 features and live restrictions render accurately. Test Oculus absent, shaders disabled, shaders enabled, and transitions both ways; verify `block_entity_distance_manual` and shader-restricted adaptive actions suspend immediately when shaders are active or unknown. Test with FerriteCore 6.0.1, ImmediatelyFast 1.5.5, ModernFix 5.28.9, and optional `entityculling` (confirm `EntityRendererCullingMixin` suppression).
5. **Adaptive Safety & Lifecycle**: Enable diagnostics + adaptive controller, lock individual settings, edit values mid-trial and while retained, switch worlds/dimensions, and trigger resource reload (`F3+T`). Confirm user edits are never overwritten by rollback and locked/incompatible actions revert cleanly.
6. **Controlled Performance Measurement**: Only after visual correctness passes, run repeated A/A and A/B frame-time captures on a controlled scene (recording mean, P95, P99, and hardware specs).
