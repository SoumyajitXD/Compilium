# Transformation conflict report

The production source inventory includes 133 mixin declaration candidates: 22 Compilium, 98 Embeddium-derived, 2 ImmediatelyFast, 3 FerriteCore and 8 ModernFix. See MIXIN_OWNERSHIP_MATRIX.md for declared annotations and selected exact target descriptors. Dynamic renderer selections vary with configuration and installed mods.

| Target/area | Ownership decision | Status |
|---|---|---|
| FontManager.setRenames | Existing FontManagerRenameMixin invalidates width cache. IF invalidates its separate resolved-font snapshot at entry and republishes after vanilla completes on render thread. | Different data keys and lifecycle. Runtime resource reload pending. |
| VertexBuffer | Renderer sampler-name optimization retains shader draw method. IF owns two dynamic upload calls, with distinct vertex/index capacities and broader shader guard. | Distinct target methods. Static callsites and GL fixture pass. |
| Universal batching / BufferBuilder / MultiBufferSource | Existing renderer owns buffer paths. Upstream universal batching, glyph delegate and atlas strategy deferred. | Critical buffer ownership and draw-order validation outstanding. |
| BlockStateBase.Cache | FerriteCore selected constructor-tail faceSturdy array sharing. No integrated ModernFix cache-array redirects imported. | Same source class contains potential standalone ModernFix cache transformations, which need real cross-mod test. |
| ModelResourceLocation | FerriteCore normalized variant string canonicalization. ModernFix location caching deferred. | Variant identity/lifecycle review and manual reload pending. |
| SimpleBakedModel | FerriteCore optional list compaction; renderer getQuads/intrinsic/accessor behavior retained. | Default off due potential mutable modded lists. |
| StateHolder | No integrated property-map/neighbor transforms. | FerriteCore's source target differs from MC 1.20.1; ModernFix overlapping StateHolder member withheld. |
| MappedRegistry / NamespacedWrapper | ModernFix owns paired geometric growth redirects. | Target/callsite checks, helper tests pass; real sparse modded registry and synchronization pending. |
| TagEntry / TagOrElementLocation | ModernFix owns immutable location/string caches atomically. | Overwrites target existing methods; no selected competing owner. |
| RegistryObject | ModernFix owns supplier-avoidance overwrite. | Forge target verified; real registration/sync pending. |
| RegistryOps$1 | ModernFix owns memoized lookup-map concurrency fix. | Constructor target verified; datapack lifecycle pending. |
| SkinManager and MultiVariant | ModernFix bounded texture-hash cache and selected model parent resolution. | Mapped targets verified; render/model/resource behavior pending. |

No competing overwrite or redirect of the exact selected new target was found with the other selected modules or baseline source inventory. Refmap and static inspection are not equivalent to transformed execution. Standalone counterpart selection is disabled before the integrated module's transformations. Existing compilium/renderer restrictions remain in force. No Mixin default injection requirement was weakened.

See component evidence for detailed restrictions, exact methods and upstream feature statuses. The broad upstream deferred transformation inventory has not been resolved for future features.
