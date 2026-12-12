# dev.10 optimization audit

The dev.9 inventory in `optimization-audit-dev9.md` remains the baseline; the following changes do not establish an in-game performance improvement.

* Block entity default-distance fast path now rejects inherited interface overrides as well as class overrides before replacing `shouldRender`. `ClassValue` caches the classification by renderer class; custom checks remain in control. Manual cap defaults to zero and is a visual trade-off, suspended when shader state is active or unknown. Check modded renderer behavior, world changes and resource reload in game.
* Manual entity scale defaults to 1.0 and reduces the standard global view scale when chosen. It includes players and modded entities, has no whitelist and is a visual trade-off. Manual distance controls exclude their matching adaptive actions to avoid no-op attribution.
* Particle light position reuse and entity and block entity renderer lookup caches remain retired, not counted as active optimizations. Empty particle bucket skip, bounded font cache, frustum fast path, particle provider cache and adaptive animation retain the lifecycle caveats in the dev.9 audit. No new renderer lookup cache was introduced.

The manual shader gate samples at render start only when the block entity cap is configured; real cost and transitions remain unmeasured. Cache invalidation, renderer replacement and cross-mod behavior are not certified by offline tests.
