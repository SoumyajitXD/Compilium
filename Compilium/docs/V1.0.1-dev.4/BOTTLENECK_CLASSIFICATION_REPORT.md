# Timing evidence

The live budget is 1000 / configured FPS in ms. At 150 FPS this is 6.667 ms. Interventions require over 7.333 ms. The target is never rewritten. VSync or a finite configured cap suspends experiments conservatively even if the cap is not binding.

STABLE describes the recent regime. The old domain count promoted coincident activity and a timer threshold to MIXED. The rich classifier now prioritizes GPU timing over coincident particle or entity counts. It requires GL time at least 80% of budget and frame mean at least 95%. This is a pressure hypothesis. Low GL time below 55% with slow frames produces a low-confidence CPU-side hint. The HUD keeps primary UNKNOWN in that case. There is no independent render-thread CPU time. No residual subtraction is used. Confidence is heuristic.

Particle attempts and loaded entities describe composition, without proving draw costs. Queue depth is unavailable live. Chunk generation, uploads, integrated-server contention, block entities and animation costs cannot be isolated. Heap and coincident collections indicate possible contamination. Shader presence alone cannot identify a dominant constraint.

The Forge START to END query excludes work outside those events. Results are polled in issue order with availability checked before retrieval. Full rings and competing elapsed queries skip submission. The live window averages distinct observed issue timestamps, requires coverage of at least half its frames and a result issued within the window under 500 ms old. A batch of completions contributes only the newest sample. HUD EMA expires separately at two seconds. No blocking result wait was added.

[Khronos query objects](https://wikis.khronos.org/opengl/Query_Object) and the [ARB timer specification](https://github.com/KhronosGroup/OpenGL-Registry/blob/main/extensions/ARB/ARB_timer_query.txt) define availability and elapsed timing. [Intel PresentMon](https://github.com/GameTechDev/PresentMon/blob/main/README-CaptureApplication.md) distinguishes frame interval, busy and elapsed times. No PresentMon capture was taken.
