# Compilium V1.1.0 ("Operation Singularity") — Stable Release

- **Target**: Minecraft `1.20.1` | Forge `47.4.32` | Java `17` (universal client/server)
- **CurseForge Release Type**: **Release**
- **Config note**: Runtime settings persisted in `config/compilium-settings.dat` override TOML defaults where applicable.
- **License**: Apache-2.0 for original Compilium work, with preserved third-party licenses/notices (`LGPL-3.0-only`, `LGPL-3.0-or-later`, `MIT`) for Embeddium/Sodium, ImmediatelyFast, FerriteCore, ModernFix, and related upstream code.

### Promotion from `1.1.0-rc.3` (Code-Frozen)
- Promoted strictly from `1.1.0-rc.3` to `1.1.0` with **zero functional code diff** (version metadata and release documentation only).
- Manual runtime validation on `compilium-1.1.0-rc.3.jar` (Minecraft `1.20.1`, Forge `47.4.32`, Java `17.0.15`, Intel UHD Graphics 730, OpenGL `4.6.0 - Build 32.0.101.7088`) passed cleanly on the tested paths:
  - Isolated test (`compilium-1.1.0-rc.3.jar` + `oculus-mc1.20.1-1.8.0.jar`, `shaders=false`, 16 RD / 16 SD, Overworld village survival): 143–163 FPS (`AVG 130–167`, `P95 9.7–12.1 ms`, `P99 13.8–16.0 ms`, GL timer `5.0–6.6 ms`, `Core switches: 8/8`, `IF 3/4 | FC 7/10 | MF 20/20`), CAIE state transitions (`COOLDOWN` -> `ACTIVE diagnostic_prediction_throttle` -> `retained after comparable windows`), `20.0 TPS` server ticks, clean save and exit, zero Compilium errors/exceptions.
  - Full modpack test (Still Watching Next, 50+ mods including Still Watching Core `1.1.1-rc.1`, Oculus `1.8.0`, EMF/ETF, Xaero's, FancyMenu, JEI, TaCZ, `shaders=false`, 13.7-minute Overworld survival): zero Compilium errors/exceptions and clean exit.
- **Unverified scope in supplied `rc.3` logs**: Overworld with `shaders=false` only (no Nether/End transition and no active shaderpack pass were recorded in those logs).

### Key Changes Included from `1.1.0-rc.3`
- Guarded `smoothstep(fogStart, fogEnd, fragDistance)` in `fog.glsl` when `fogEnd <= fogStart` to eliminate latent GLSL undefined behavior on Intel UHD Graphics 730 OpenGL 4.6 drivers.
- Added one-shot per-dimension/shader-toggle diagnostic log in `FogRendererExtrasMixin` / `CompiliumFogController` with null-safe section counts in `SodiumWorldRenderer`.
- Fixed double worker-thread restart on dimension transitions in `WorldRendererMixin.onReload()` by skipping reloads when `this.level != this.renderer.getWorld()`.
- Replaced bare `unknown` HUD workload line during warmup with `"Workload collecting baseline"` and exposed `frames <n>/60` progress.
- Added `CamlEngine.observeWindowAndPredict(...)` so full aggregated windows with `exogenousWorkloadShift == true` unlock sustained chaos immediately while single-frame spikes remain vetoed.

# Compilium V1.1.0-dev.1 — development checkpoint

- Created isolated source from verified V1.0.3-dev.1 recovery archive. Previous candidate preserved.
- Extracted physical-client initialization from the common mod entrypoint. Added a side-separated renderer compatibility entrypoint and early renderer plugin side check.
- Source-integrated two ImmediatelyFast transformations, three FerriteCore transformations (one default disabled), and eight ModernFix transformations across six feature groups.
- Introduced early restart-only selection for the three modules, atomic group toggles, physical-side restrictions, per-component standalone precedence and Oculus/Iris upload guard.
- Extended Advanced HUD optimization diagnostics with group-selection status. Preserved existing Minimal/Detailed displays and CAIE behavior.
- Added focused helper, policy and class-linkage regression coverage and isolated synthetic benchmarks.
- Preserved upstream license terms, exact available source fingerprints and modification records.
- Built two byte-identical engineering JARs with Java 17. Integrated regression count is now 426. Full component parity and runtime qualification remain pending.

**Status: partially integrated.** The local engineering JAR is not an offline-qualified installation candidate.

# Compilium 1.0.3-dev.1

- Complete the Video Settings branding migration with an 80 × 80 approved logo derivative; preserve the existing root JPEG and all rendering/navigation behavior.
- Clarify the integrated Embeddium renderer startup configuration diagnostic.
- Reduce uncontended font-width cache invalidation-check overhead while keeping the existing cross-thread invalidation protocol.
- Add automated branding integrity and packaging verification, extend font cache reload regression coverage, and test CAIE at 74 FPS.
- Retain supported renderer compatibility, CAIE lifecycle behavior, user permissions, HUD modes and configuration migration.

Development candidate. See the regression, compatibility and packaging reports for offline qualification details; in-game testing remains pending.

# Compilium V1.0.2 — Branding Update

- Replaced the existing Compilium logo with the new minimal visual identity.
- Preserved the complete V1.0.1 performance engine, features, configuration and compatibility behavior.

This is a branding-only maintenance release. No functional performance or gameplay changes have been introduced.

# Change log 1.0.1

Changes since 1.0.0, including Dev.1 through Dev.4 work:

- CAIE can run independently of HUD and developer diagnostics; evaluates movement-aware eligible windows, handles interruption, reload and shader changes with warm-up and ownership safety, uses conservative GPU and workload evidence, and applies bounded, reversible trials and cooldowns.
- Separates behavior profile and FPS target; preserves user customization and enables transactional recommended optimizations. Eight quality-preserving core settings default enabled for new configurations.
- Improves diagnostic frame interval statistics and visible sample requirements, GPU elapsed query freshness and collision handling, optional local benchmark capture and trace.
- Reduces telemetry ring-window scan and selected hot-path allocations. Refines state and compatibility reporting, notably when Oculus restricts actions.
- Final campaign corrects misleading sub-one-FPS rounding, historical suspension labeling, observation evidence age, unobserved ambient-particle telemetry and yaw wrap handling. Retains existing action and lifecycle safety.

Actual performance and active shader compatibility require developer runtime verification.
