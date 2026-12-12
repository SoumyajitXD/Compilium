# Production mixin audit — dev.9

## Evidence and findings

The supplied crash report identifies `StringSplitterMixin` failing during Mixin APPLY because the `widthProvider` shadow was absent in production. The loaded dev.8 artifact was identified in the earlier investigation; this is not evidence of a post-fix game launch. In the crash-fix candidate the development field is replaced by an accessor. Its generated refmap maps `widthProvider` to `f_92333_:Lnet/minecraft/client/StringSplitter$WidthProvider;`, matching the Forge 47.4.29 SRG target. The handler invokes the accessor, and its thread-local text sink releases its provider after use, including on exceptions. Font width caches are invalidated by the font rename hook and resource reload machinery; custom fonts and reload behavior still need runtime testing.

The annotation processor is configured for Mixin 0.8.5, the ForgeGradle MCP-to-SRG mapping file and a generated `searge` refmap; the JAR includes that refmap and is reobfuscated. In the failed dev.8 artifact the shadow field remained named `widthProvider` in the production mixin and no usable mapping for it existed. The exact mechanism by which this build's shadow remapping failed has not been established. Do not generalize the finding to every shadow.

Two additional unmapped shadow fields existed in the production crash-fix candidate: `ParticleProviderCacheMixin.providers` and `level`. Inspection of the Forge 47.4.29 SRG JAR established target names `f_107293_:Ljava/util/Map;` and `f_107287_:Lnet/minecraft/client/multiplayer/ClientLevel;`. These two fields were replaced with mapped accessors. The freshly generated refmap contains both entries. This is a targeted correction, not a blanket ban on shadows.

The first static verification run rejected the `LevelRendererAdaptiveMixin` `@ModifyArg`: `Entity.setViewScale(D)V` is not invoked in `renderLevel`; Forge 47.4.29 production bytecode invokes it from `updateRenderChunks`, SRG `m_194362_`. The target was corrected and its freshly generated mapping checked. Its actual transformed behavior remains untested.

## Target inventory

All 14 configured mixins target vanilla Minecraft classes, including Forge-patched vanilla classes. No configured mixin directly targets Forge, Embeddium, Oculus, or another optional-mod class. The plugin conditionally suppresses entity culling when EntityCulling is detected and suppresses all mixins on non-client distributions. This classification does not prove cross-mod transformation compatibility or optional-dependency classloading.

| Target | Mixins |
| --- | --- |
| ParticleEngine | ParticleEngineMixin, ParticleEngineRenderMixin, ParticleProviderCacheMixin |
| Frustum | FrustumAccessor |
| EntityRenderer | EntityRendererCullingMixin, EntityNameTagMixin |
| EntityRenderDispatcher | EntityRenderDispatcherShadowMixin |
| LevelRenderer | LevelRendererAdaptiveMixin |
| BlockEntityRenderDispatcher | BlockEntityRendererDistanceMixin |
| Font | FontWidthMixin |
| FontManager | FontManagerRenameMixin |
| StringSplitter | StringSplitterMixin |
| TextureAtlas | TextureAtlasAnimationMixin |
| ClientLevel | ClientLevelAnimateTickMixin |

## Verification levels

`verifyProductionMixinTargets` inspects the packaged, reobfuscated JAR with ASM against the locally cached Forge 47.4.29 SRG artifact. It checks configured mixin and target class existence, existing shadow field/method names and descriptors, mapped accessors and invokers, injector method mappings and descriptors, selected INVOKE instructions and ordinals, and integer constants. Unsupported injector types, slices and unsupported instruction selectors fail the task. `verifyProductionJar` depends on the check. With Java 17, the focused offline task passed for 14 mixins and 33 static checks after the two fixes. The wrong LevelRenderer instruction target served as an observed negative case, but deliberately constructed malformed mappings, descriptors and missing-class fixtures have not been added.

This is **partial static and bytecode inspection**, not comprehensive Mixin verification. In particular, it does not apply Mixin, simulate dependency transformers, validate all injection counts or callback signatures, prove instruction semantics or all ordinal/slice interactions, exercise plugin selection, or test absent optional mods. Basic HEAD/RETURN/TAIL selectors are accepted without a complete instruction-count proof. Mapped member owner, inheritance, AP warnings, `require`/`expect`/`allow`, and future annotation forms require further work. It relies on a ForgeGradle cached SRG JAR and fails if that artifact is absent. The ordinary `build` task invokes the static mixin task; qualification must also explicitly run `verifyProductionJar` for the other packaging checks. Compile warnings must still be reviewed. A passing task does not prove that another mod will leave the selected instruction unchanged.

Actual production Mixin application has not been performed in an isolated harness. Full Minecraft runtime startup, resource reload, shader and mod-stack validation remain the developer's manual tests. These limitations preclude a PRODUCTION-MIXINS-VERIFIED or RUNTIME-VALIDATED verdict. The historical `MIXIN_COLLISION_AUDIT.md` claiming there are no production mixins describes an obsolete state and must not be used as the current inventory.

