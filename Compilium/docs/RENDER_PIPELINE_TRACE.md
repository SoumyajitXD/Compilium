# Render Pipeline Trace — Minecraft 1.20.1 / Forge 47.4.22

This is a source-level map, not a performance claim. Vanilla/Forge surfaces
were inspected from the local mapped Forge 1.20.1 sources and decompiled joined
client sources on 2026-08-22. Embeddium/Oculus notes are deliberately limited
to inspected sources and runtime evidence recorded in release validation.

## Entity path

`ClientLevel.entitiesForRendering` -> `LevelRenderer.renderLevel` ->
`EntityRenderDispatcher.shouldRender(entity, frustum, cameraX/Y/Z)` plus
chunk/section and camera exclusions -> outline or normal `MultiBufferSource` ->
`EntityRenderDispatcher.render` resolves the renderer and emits vertices ->
`BufferSource.endBatch` flushes render types -> draw.

Forge adds events/extensions around the normal renderer contracts; it does not
replace the above collection contract. Embeddium replaces and accelerates chunk
rendering, mesh building, visibility, buffer management, and draw submission.
It is therefore **DO NOT DUPLICATE** for chunk visibility/buffer submission.
The retired Compilium pre-dispatch entity check ran after upstream collection
and was measured regressive; it remains retired.

## Block-entity path

Visible render chunks from `LevelRenderer` -> each chunk's block-entity list ->
pose translation and destruction-overlay buffer choice ->
`BlockEntityRenderDispatcher.render` (renderer lookup/visibility/render) ->
shared `BufferSource` render-type flushes -> draw.

The visible-chunk producer is already coupled to terrain visibility and
Embeddium's chunk renderer. **DO NOT DUPLICATE** visible-chunk culling, section
selection, mesh buffering, or renderer dispatch without a separately measured
bottleneck. The former fixed-range dispatcher pre-check is retired.

## Particle path

Packets/commands/mod calls -> `ParticleEngine.createParticle` -> provider map
lookup -> provider allocation -> `particlesToAdd` -> tick drains into
per-render-type queues. `ParticleEngine.tick` ticks each queue and tracking
emitters. Every world frame `LevelRenderer.renderLevel` ->
`ParticleEngine.render` -> light-texture/state setup -> per render type ->
particle vertex emission -> type end/buffer draw -> light/state cleanup.

Forge extends this with custom `ParticleRenderType` ordering and optional
frustum culling. In the local Forge source, empty particle queues still enter
the render method and execute light/state setup before iterating the (empty)
map. A fresh 43-second Forge+Embeddium JFR sampled this method, but did not
establish it as a dominant cost; consequently no empty-path Mixin was added.
The former creation-time admission module was retired in this pass: the required
saturated paired benchmark and Oculus shader visual matrix are not complete.

Embeddium has particle billboard/sprite-animation work. Oculus 1.8.0 injects
at `ParticleEngine.render`; its fantastic mode partitions opaque/translucent
particle phases and redirects render-type/shader selection. Particle render
hooks are therefore **DO NOT DUPLICATE** under Oculus. Only spawn-side policy
or a proven state-equivalent empty fast path remain viable research lanes.

## GUI/HUD path

`GameRenderer.render` -> `Minecraft.gui.render` (HUD) and active `Screen.render`
-> `GuiGraphics`/font/item renderers -> immediate vertices or `BufferSource` ->
render-type flush/draw. Forge events can add overlays and screens. This is an
Immediate-mode/buffer batching surface: **DO NOT DUPLICATE** while
ImmediatelyFast is present; Compilium has no GUI/HUD hook.

## Lightmap, sky, fog, and environment

Per tick `LightTexture.tick` perturbs flicker and marks the light map dirty.
`GameRenderer` invokes `LightTexture.updateLightTexture`; when dirty, vanilla
reads level sky brightness/lightning, gamma, darkness, night vision/conduit
vision, and world effects, computes a 16x16 image, and uploads the dynamic
texture. `LevelRenderer.renderLevel` computes fog through `FogRenderer`, then
sky through `renderSky`, and terrain fog before terrain submission.

The dirty flag is intentionally set each tick, and Forge/mod hooks and shader
renderers may change lightmap semantics. A cache would need to include all of
those inputs and prove Oculus shader equivalence. It is **DO NOT DUPLICATE**
until a controlled lightmap hotspot and shader-on validation demonstrate an
independent opportunity.

## Buffer/state and draw ownership

`LevelRenderer` sets fog/clear/lighting state, renders chunk layers, then
entities/block entities/particles through shared buffers and explicit
render-type flushes. Embeddium owns high-impact chunk buffer construction,
upload, sorting, and draw batching. Oculus interposes shader/framebuffer
pipeline work when shaders are enabled. ImmediatelyFast targets immediate-mode
buffer upload, GUI/text, particles, entities/block entities, and framebuffer
switching. Compilium must not reproduce any of these surfaces absent profile
evidence showing a remaining independent cost and coexistence validation.

Oculus 1.8.0 additionally wraps entity/block-entity buffers for shader IDs,
interposes `LevelRenderer` pipeline stages, and injects lightmap/fog/GUI paths.
These are all **DO NOT DUPLICATE** while Oculus is present.

## Current decision

The zero-particle state work is a candidate, not an implemented optimization:
the current JFR provides occurrence evidence only, not magnitude. The lightmap
cache and all renderer/buffer work are rejected for this pass because their
invalidation or overlap risks exceed the available profile evidence. Compilium
currently has no production render Mixin or optimization module; the trace is
the boundary for a future profile-led redesign, not authorization to add one.
