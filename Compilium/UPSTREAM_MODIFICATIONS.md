# Upstream modifications

Module code is source-integrated, built with the existing Java 17 renderer, and registered in isolated Mixin configs. All three use the same early policy plugin. The original upstream mods are not registered as independent Forge mod IDs.



| Original | Adaptation |
| --- | --- |
| `fast_text_lookup/MixinFontManager.java` | `FastFontLookupMixin.java` and `FontLookupSnapshot.java`. Port Yarn class/member names to official Minecraft 1.20.1 mapping. Snapshot the resolved single-hop rename map after successful render-thread reload or rename. Invalidate on HEAD of reload, close or rename; bypass off-thread lookup and mutable rename maps. Delegate missing IDs to the original lookup. Immutable snapshot preserves FontSet identities. |
| `fast_buffer_upload/MixinVertexBuffer.java` and Apple guard from `ImmediatelyFast.windowInit` | `FastBufferUploadMixin.java` and `BufferUploadPolicy.java`. Use separate vertex/index capacity, start unallocated, retain capacity when subdata is used, fall back for empty data/static/unknown GPU using original upload call. Query GPU only in the actual render-thread upload path. Disable on Oculus/Iris presence pending runtime shader checks. |
| Both upstream mixin configs | New `compilium.immediatelyfast.mixins.json` under main resources; uses combined refmap and shared upstream selector; entries exclusively client. |
| Config, entry point, original service and API | Shared Compilium upstream restart-required configuration/plugin; no duplicate config lifecycle, standalone registration, services, upstream mod IDs or misleading API identity. |

## Validation

JDK 17 `javac --release 17 -proc:none` against the baseline mapped 47.3.0 artifact compiled both mixins, two helpers and four JUnit tests. Direct JVM invocation of those four test methods passed. Five compiler warnings concern Dist.CLIENT annotations because the isolated classpath omitted Forge distmarker. Full Gradle Mixin annotation processing, reobfuscation, and runtime application still require the main integration build. No Minecraft process was launched. No generated or upstream file was modified.

## FerriteCore


All three integrated mixins use default Mixin priority 1000, required injection (config defaultRequire 1). No overwrite or redirect is added. Forge 47.4.29 mapped targets independently inspected with JDK javap -p -s/-c.

| Feature owner / mixin | Targets, descriptor and point | Conflict finding and gating |
|---|---|---|
| FerriteCore-derived `blockstatecache.FaceSturdyCacheMixin` | `BlockBehaviour$BlockStateBase$Cache.<init>(Lnet/minecraft/world/level/block/state/BlockState;)V` TAIL; mutable shadow `faceSturdy:[Z`. Common, vanilla constructor completed. | No existing Compilium direct field transformation found. ModernFix dynamic cache changes can alter cache construction frequency; semantic merge requires root review. Do not enable separate standalone FerriteCore transforms. |
| FerriteCore-derived `mrl.ModelResourceLocationMixin` | `ModelResourceLocation.<init>(Lnet/minecraft/resources/ResourceLocation;Ljava/lang/String;)V` and `<init>(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V` TAIL; mutable shadow `variant:Ljava/lang/String;`; require 2. Physical client. | Verified constructor normalization. ModernFix model location caching composes with immutable string canonicalization, but any competing variant-field transformation must be ruled out in final merge. |
| FerriteCore-derived `modelsides.SimpleBakedModelMixin` | `SimpleBakedModel.<init>` TAIL, three Forge descriptors: `(Ljava/util/List;Ljava/util/Map;ZZZLnet/minecraft/client/renderer/texture/TextureAtlasSprite;Lnet/minecraft/client/renderer/block/model/ItemTransforms;Lnet/minecraft/client/renderer/block/model/ItemOverrides;)V`, same arguments plus one or two `Lnet/minecraftforge/client/RenderTypeGroup;` before `)V`. Shadows `culledFaces:Ljava/util/Map;`, `unculledFaces:Ljava/util/List;`. Physical client. | Embedded renderer intrinsic getQuads overload (priority 700) dispatches to unchanged vanilla getQuads; accessor of blockRenderTypes unchanged. Runtime list mutation compatibility unknown so default off. |

Deferred conflicting transformations remain absent: StateHolder overwrite and table get redirects, And/Or/KeyValueCondition getPredicate overwrites, MultiPartBakedModel map get/put redirects and builder allocation redirect, shape-field accessors, BakedQuad vertex accessor and builder head injections, threading-detector acquire/release overwrites and constructor hooks. No access widening or descriptor-changing ASM transforms imported.



# ModernFix source adaptations and transformation ownership

For each initial member, package relocation and explicit component license notice were added. Upstream class-level client annotations were translated into the separate client list in compilium.modernfix.mixins.json. Existing renderer refmap is reused and common pre-transform plugin owns compatibility/gating. The selected common classes have no client-class imports.

| Class and target | Selector and descriptor (Mojmap) | Priority / transform | Modification | Required regression |
|---|---|---|---|---|
| TagEntryMixin / net.minecraft.tags.TagEntry | elementOrTag()Lnet/minecraft/util/ExtraCodecs$TagOrElementLocation; | 1000 overwrite | Unique volatile location cache (immutable result), preserves exact original fields | tag and element codecs round trip, optional/required tag IDs, concurrent reads |
| TagOrElementLocationMixin / net.minecraft.util.ExtraCodecs$TagOrElementLocation | decoratedId()Ljava/lang/String; | 1000 overwrite | Unique volatile string cache | tagged and untagged ID exact equality, concurrent reads |
| RegistryObjectMixin / net.minecraftforge.registries.RegistryObject | get()Ljava/lang/Object; | 1000 overwrite, remap=false | Original null-error message retained and supplier avoided | registered object identity, absent object error, sync/freeze, Forge version target |
| MappedRegistryMixin / net.minecraft.core.MappedRegistry | registerMapping(ILnet/minecraft/resources/ResourceKey;Ljava/lang/Object;Lcom/mojang/serialization/Lifecycle;)Lnet/minecraft/core/Holder$Reference; | 1000 redirect ObjectList.size(I)V | Preserves exact logical list size and entry ordering; grows backing array geometrically | two JUnit helper cases; then registry ID, sparse growth, sync and modded snapshot correctness |
| NamespacedWrapperMixin / net.minecraftforge.registries.NamespacedWrapper | onAdded(Lnet/minecraftforge/registries/RegistryManager;ILnet/minecraft/resources/ResourceKey;Ljava/lang/Object;Ljava/lang/Object;)Lnet/minecraft/core/Holder$Reference; | 1000 redirect ObjectList.size(I)V, remap=false | Same helper as above. Helper clamps requested capacity if next power of two overflows int | same sparse ID tests plus Forge wrapper and modded registry sync |
| RegistryOpsMemoizedMixin / net.minecraft.resources.RegistryOps$1 | <init>(Lnet/minecraft/resources/RegistryOps$RegistryInfoLookup;)V | 1000 RETURN inject | Replaces initialized lookup HashMap with ConcurrentHashMap; no null keys/values on normal typed contract | concurrent memoization, same result for absent Optional, datapack reload |
| SkinManagerMixin / net.minecraft.client.resources.SkinManager | registerTexture(Lcom/mojang/authlib/minecraft/MinecraftProfileTexture;Lcom/mojang/authlib/minecraft/MinecraftProfileTexture$Type;Lnet/minecraft/client/resources/SkinManager$SkinTextureCallback;)Lnet/minecraft/resources/ResourceLocation; | 1000 redirect MinecraftProfileTexture.getHash()Ljava/lang/String; | Same 60 second expiration, plus 4096 entry maximum to bound retained texture object keys | expiry, eviction, same hash and texture lookup; repeat skins and resource reload |
| MultiVariantMixin / net.minecraft.client.renderer.block.model.MultiVariant | resolveParents(Ljava/util/function/Function;)V | 700 overwrite | Same single-variant fast path and input encounter-order dedup as upstream | repeated parent IDs, empty/single/multiple variants, resource reload, modded model extensions |

The original two registry list redirects are one feature-group, and both TagEntry and TagOrElementLocation transforms are one feature-group. The partial original mojang_registry_size group's StateHolder empty-neighbor optimization is disabled for overlap with intended FerriteCore ownership. The other four model_optimizations mixins remain deferred because properties and cached model predicates overlap memory/model lifecycle. ModernFix source inventory includes every discovered mixin declaration, including deferred groups and default restrictions. The listed direct imports do not introduce new upstream dependencies.

Baseline offline target evidence: inspected Forge 47.3.0 sources and javap output of all eight target declarations from the immutable baseline development artifact. Mixin target method and invocation locations are present. Exact 47.4.x compiled-bytecode checks remain pending. No real mixin startup, lifecycle, server or rendering validation was performed.

The RegistryListUtilTest cases assert logical list size, retained values, sparse null padding and shrink/regrow behavior. They are fixtures for source helper semantics rather than a claim of transformed registry correctness or runtime qualification. No performance/heap improvement is claimed; list capacity growth trades backing-array slack against fewer repeated copies. Tag caching likewise trades some retained heap for reduced repeated conversion allocation.


## Forge 47.4.29 static verification and coexistence

All eight target classes and exact Mojmap descriptors above were independently resolved in the cached Forge 1.20.1-47.4.29 official-mapped JAR using javap -p -s -c. The relevant shadow fields match. MappedRegistry.registerMapping and NamespacedWrapper.onAdded call ObjectList.size(I)V at bytecode offsets 233 and 51 respectively. SkinManager invokes MinecraftProfileTexture.getHash() at offset 4 of its three-argument registerTexture overload. RegistryOps$1 constructor takes RegistryInfoLookup, initializes the lookups HashMap, and reaches RETURN at offset 20. No discrepancy observed relative to the previous target audit. Evidence: target-bytecode-forge-47.4.29.txt. Forge 47.4.32 mapped cache artifact was unavailable at the equivalent expected path; separate validation pending.

Current integrated FerriteCore transformations target BlockStateBase.Cache, ModelResourceLocation and SimpleBakedModel. ImmediatelyFast targets FontManager and VertexBuffer. None matches the eight selected ModernFix target classes. Models and resources continue to require combined lifecycle checks. Standalone ModernFix can see no installed ferritecore mod ID and warn or enable its fallback StateHolder empty-neighbor optimization. The integrated FerriteCore slice does not target StateHolder; no direct duplicate presently. Standalone ModernFix cache_blockstate_cache_arrays redirects enum values in the BlockStateBase.Cache constructor while integrated FerriteCore deduplicates faceSturdy at its TAIL: distinct callsites/fields, yet combined runtime qualification remains unperformed. ModernFix standalone experimental dynamic resources remains default disabled upstream; if enabled by a user, renderer and model interactions need explicit validation. ModernFix's own mixins are disabled via the unified module gate when a standalone ModernFix mod is present.

Java 17 reduced classpath compilation with -proc:none --release 17 passed (all eight mixins and helper), with five warnings about Dist.CLIENT metadata missing from the reduced classpath. This confirms Java source compatibility but does not validate the annotation processor or refmap. Both actual JUnit fixture methods executed directly in an isolated Java 17 process and passed; runner used direct invocation instead of Gradle/JUnit platform.
