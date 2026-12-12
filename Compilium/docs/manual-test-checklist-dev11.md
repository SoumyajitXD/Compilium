# Manual test checklist — dev.11

Experimental candidate only. Record exact JAR hash, Java, Forge, Embeddium, optional mod and shader versions. Back up settings and use a disposable world.

1. Check startup, font rendering, language/resource reload and shutdown with Forge 47.4.29 and Embeddium 0.3.31; inspect logs for Mixin failures.
2. Check default and opted-in block-entity distance with normal, custom, off-screen, large and moving renderers. Configure valid type and namespace exemptions in the client TOML, reload and verify replacements and reset.
3. Test Oculus absent, present with shaders off, on, unknown if reproducible, and both transitions; verify caps suspend in unsafe states and active actions roll back. Test other listed optional mods individually before combinations.
4. Start adaptive actions, lock each affected setting, edit settings during trials, switch worlds and reload resources/configuration. Confirm user changes survive and no protected value remains adaptively changed after revalidation.
5. Collect controlled repeated A/A and A/B frame-time measurements only after visual correctness is established. No automatic game test was run.
