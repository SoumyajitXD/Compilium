# Optimization Ownership Matrix — Minecraft Forge 1.20.1 (Forge 47.4.22)

## Overview

The Minecraft Forge 1.20.1 optimization mod ecosystem is mature, modular, and heavily specialized. The primary performance domains are already owned by established, purpose-built optimization mods. Attempting to introduce generic hooks or duplicate logic in saturated domains creates severe collision risks, visual glitches, or measured performance regressions.

This matrix documents the actual ecosystem ownership, proven costs from profiling, established techniques, and whether any legitimate, defensible white space exists for Compilium.

---

## Ecosystem Ownership & White Space Map

| Domain | Current Owner(s) | Proven Cost? | Existing Technique | Compilium White Space | Risk |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Terrain rendering** | Embeddium (Sodium port) | High (dominant rendering workload) | Modern OpenGL 3.3/4.3/4.6 Multi-Draw Indirect (`glMultiDrawElementsBaseVertex`), compact 16-byte vertex formats, multithreaded chunk meshing worker pool, hierarchical occlusion culling. | **NONE (DO NOT DUPLICATE)**. Embeddium is the mandatory client baseline; Compilium must never touch chunk builders, terrain vertex buffers, or section managers. | Critical (crashes, mesh corruption) |
| **Immediate rendering** | ImmediatelyFast | High in GUI/HUD/text | Streaming buffer batching, glyph caching, OpenGL state change reduction, framebuffer switch reduction. | **NONE (DO NOT DUPLICATE)**. Handled completely by ImmediatelyFast; no GUI/text hook in Compilium. | High (UI tearing, font desync) |
| **Entity visibility** | EntityCulling, MoreCulling | Historical pre-check trial was regressive | Background asynchronous voxel raymarching against entity Axis-Aligned Bounding Boxes (AABB). | **NONE PROVEN (RETIRED)**. The tested naive distance/dispatcher pre-check regressed by about +2.75% mean median frame time. Historical evidence does not justify a variant or a general ownership claim. | High (entity clipping, regression) |
| **Block-entity rendering** | Embeddium, EntityCulling | Historical fixed-range pre-check trial was regressive | Embeddium section integration, async voxel raymarching culling. | **NONE PROVEN (RETIRED)**. The tested fixed-range pre-check regressed by about +5.27% mean median frame time. Historical evidence does not justify a variant or a general ownership claim. | High (invisible chests/machines, regression) |
| **Particles** | Embeddium, Oculus | Not measured in a valid V2 steady-state workload | Embeddium sprite animation batching; Oculus Fantastic particle stage partitioning. | **NONE PROVEN (RETIRED)**. The historical fastpath/admission ideas lack controlled saturation and Oculus visual evidence; no local CPU percentage is claimed. | High (shader particle desync) |
| **Memory** | FerriteCore, ModernFix | High in large modpacks | FerriteCore `FastMap` neighbor tables, `BakedQuad` deduplication, `StateDefinition` compression; ModernFix dynamic resource eviction. | **NONE (DO NOT DUPLICATE)**. Modifying blockstate or model memory structures creates extreme mixin collision risks with FerriteCore. | Critical (memory corruption, mixin crashes) |
| **Startup / loading** | ModernFix | High boot time/RAM in modpacks | Parallelized asset loading, DFU optimizations, on-demand lazy dynamic model baking (`dynamic_resources`). | **NONE (DO NOT DUPLICATE)**. Fully owned by ModernFix. | Critical (classloading deadlocks) |
| **Game logic** | Radium / Canary (Lithium family) | High in singleplayer / server | Spatial partitioning (`SectionedEntityCache`, `EntityLookup`), voxel shape collision caching, optimized pathfinding, brain schedules. | **NONE (DO NOT DUPLICATE)**. Compilium is client-only; must not modify server physics, AI, or entity ticking logic. | Critical (world desync, broken mob AI) |
| **Chunk streaming** | Radium, ModernFix | Moderate to high during traversal | Optimized chunk ticket propagation (`DistanceManager`), POI caches, lighting batching. | **NONE PROVEN**. Profile indicates chunk I/O and vanilla palette access; no unowned client bottleneck identified. | High (chunk loading lag, race conditions) |
| **Forge event dispatch** | Forge internals (`EventBus`) | Not measured in a valid V2 steady-state workload | ASM-generated event listeners, fast array iteration over priority tiers. | **NONE PROVEN**. No local V2 measurement establishes the dispatch loop as a bottleneck. Modifying EventBus risks ModLauncher contracts. | Critical (cancellation/priority desync) |
| **Capabilities** | ModernFix (`faster_capabilities`) | Not measured in this Compilium investigation | Provider array caching, empty lookup short-circuiting in ModernFix. | **NARROW HYPOTHESIS ONLY (NOT PROVEN)**. External ecosystem observations are not local MSPT estimates. Any capability work requires measured modded profiling proof and must yield to ModernFix. | High (item duplication, energy desync) |
| **Registries** | Forge (`ForgeRegistry`), FerriteCore (`mrl`) | Not measured in a valid V2 steady-state workload | Cached field access in `RegistryObject.get()`, `ResourceLocation` deduplication. | **NONE PROVEN**. Do not claim negligible steady-state impact without a workload-specific measurement. | High (datapack/sync breakage) |
| **Networking** | Vanilla Netty, Krypton | Low to moderate in singleplayer | Netty pipeline flushes, ByteBuf pooling. | **NONE PROVEN**. Bypassing singleplayer ByteBuf serialization breaks Forge custom packet codecs and mutators. | Critical (packet corruption, disconnects) |
| **Integrated server** | Radium, Krypton | Moderate (GC bursts, MSPT spikes) | Spatial query acceleration, chunk ticket propagation, Netty pooling. | **NARROW HYPOTHESIS ONLY (NOT PROVEN)**. Singleplayer stutter is caused by server burst contention, but safe client-side intervention is unproven. | High (tick desync, simulation latency) |
| **Resource / model processing** | ModernFix, FerriteCore | High at launch | On-demand dynamic baking, quad deduplication. | **NONE (DO NOT DUPLICATE)**. Meshing hooks risk thread contention with Embeddium chunk worker threads. | Critical (worker thread crash) |
| **Frame pacing** | No Compilium-owned surface established | Not measured in a valid V2 steady-state workload | Frame rate limiters and VSync are configuration mechanisms, not evidence of a safe optimization gap. | **POTENTIAL V2 RESEARCH LANE (NOT YET PROVEN)**. No local estimate of low-frame improvement exists; investigate only if new telemetry identifies a safe, controllable cause. | Medium to High (latency/correctness risk) |
| **Shader compatibility** | Oculus (Iris port) | High when shaders enabled | Iris shaderpack pipeline, shadow passes, custom uniform buffers, deferred G-buffers. | **NONE (COMPATIBILITY BOUNDARY)**. Compilium must never wrap or intercept render stages modified by Oculus; requires visual QA. | Critical (shader crashes, visual artifacts) |

---

## Key Strategic Conclusions

1. **Saturated Territories:** Rendering pipeline (Embeddium), Immediate mode / UI (ImmediatelyFast), Memory compression (FerriteCore), Startup / Dynamic Models (ModernFix), and Game Logic (Radium/Canary) are thoroughly owned.
2. **Retired Strategies:** Pre-dispatch culling for entities, block-entities, and particles is completely retired due to measured regressions and shader incompatibilities.
3. **Plausible White Space:** The only plausible white spaces for Compilium are:
   - **Frame Pacing & Micro-Stutter Amortization:** Investigating 1% / 0.1% low frame times and micro-stutter mitigation without altering game simulation.
   - **Automated Diagnostic & Benchmark Harness:** A neutral, reproducible A/A + A/B recorder and telemetry pipeline. Its overhead must be measured or bounded; it must not be described as literal zero overhead.
4. **Current Status:** No candidate has met the material, representative, safe, non-overlapping, and benchmarkable gate. Therefore, no optimization candidate is selected for implementation at this stage.
