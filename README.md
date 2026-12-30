<div align="center">

<img src="Assets/02-Project-Banners/Compilium-GitHub-Header.jpg" alt="Compilium — intelligent Minecraft performance optimization" width="100%">

# Compilium

**Intelligent optimization. Efficient rendering. Smoother gameplay.**

![Latest release](https://img.shields.io/badge/Latest-1.1.0-22c55e?style=flat-square)
![Minecraft](https://img.shields.io/badge/Minecraft-1.20.1-568b3e?style=flat-square)
![Forge](https://img.shields.io/badge/Modloader-Forge-d49b50?style=flat-square)
![Java](https://img.shields.io/badge/Java-17-e76f00?style=flat-square)
![Environment](https://img.shields.io/badge/Environment-Universal-2563eb?style=flat-square)
![License](https://img.shields.io/badge/License-Apache_2.0_%2B_LGPL_3.0_%2B_MIT-64748b?style=flat-square)

[**Download V1.1.0**](https://github.com/SoumyajitXD/Compilium/releases/download/v1.1.0/compilium-1.1.0.jar) · [CurseForge](https://www.curseforge.com/minecraft/mc-mods/compilium) · [Source code](Compilium/) · [Report an issue](https://github.com/SoumyajitXD/Compilium/issues) · [Licensing](Compilium/LICENSING.md)

<img src="Assets/01-Core-Identity/Compilium-Logo-Minimal.jpg" alt="New Compilium minimal logo" width="120">

</div>

---

## Performance, engineered.

Compilium is an open-source performance platform for **Minecraft Java Edition 1.20.1 on Forge**. The universal bundled JAR combines an integrated Embeddium-derived client renderer, lightweight core optimizations, adaptive performance policies and advanced graphics controls. Its rendering and video-settings features run on the client.

Rather than chasing maximum FPS alone, Compilium is designed to improve the efficiency of rendering, the consistency of frame delivery and the responsiveness of gameplay — while giving players control over the trade-offs.

## Smart AI — adaptive performance engine

![Compilium adaptive engine — conceptual illustration](Assets/03-Feature-Cards/Compilium-Feature-Adaptive-Engine.jpg)

Minecraft's rendering workload changes constantly. Compilium's Smart AI engine uses gameplay context, performance observations and feedback to guide configurable optimization decisions.

| Observe | Evaluate | Adapt | Learn |
| --- | --- | --- | --- |
| Monitor frame behavior and gameplay context. | Evaluate available optimization policies. | Adjust supported workloads within configured limits. | Use feedback to inform future decisions. |

Smart AI uses lightweight, local adaptive decision-making, including contextual policy selection. It is **not generative AI**, does not require an LLM and does not depend on an external AI service.

## One engine. Two approaches.

![Compilium rendering engine — conceptual illustration](Assets/03-Feature-Cards/Compilium-Feature-Rendering.jpg)

| Core optimization | Adaptive optimization |
| --- | --- |
| Integrated Embeddium/Sodium-derived rendering foundation | Configurable performance targets |
| Particle processing and visibility improvements | Performance-aware particle controls |
| Renderer and resource caching | Adaptive entity rendering distance |
| Reduced redundant operations and avoidable allocations | Cloud and rendering controls |
| Frame-time observations and diagnostics | Context-aware policies and feedback-driven decisions |

Core optimizations aim to preserve existing visual behavior. Adaptive optimizations may adjust supported visual settings when enabled to balance performance and quality. The two approaches complement each other rather than treating reduced graphics quality as an unconditional performance improvement.

## Your hardware. Your settings.

![Compilium customization — conceptual illustration](Assets/03-Feature-Cards/Compilium-Feature-Customization.jpg)

Compilium integrates advanced video settings with a dedicated dashboard for managing its performance systems.

- Configurable performance presets and FPS targets.
- Smart AI and adaptive optimization controls.
- Graphics settings and quality preferences.
- Performance HUD, FPS and frame-time diagnostics.
- Configuration safeguards and recovery mechanisms.

Access the dashboard through **Options → Video Settings → Open Dashboard**.

> Feature illustrations are conceptual artwork, not in-game screenshots or measured benchmark results.

## V1.1.0 — Operation Singularity

![Performance and efficiency](Assets/04-Description-Sections/Compilium-Section-Performance.jpg)

**V1.1.0 is the latest stable release**, built for Minecraft 1.20.1 / Forge 47.4.32 / Java 17. It consolidates the renderer, selected upstream adaptations, configuration migration, fog hardening and adaptive-engine reliability work developed since V1.0.2.

Download the [published universal JAR](https://github.com/SoumyajitXD/Compilium/releases/download/v1.1.0/compilium-1.1.0.jar), read the [V1.1.0 GitHub release notes](https://github.com/SoumyajitXD/Compilium/releases/tag/v1.1.0), or verify the artifact against [Releases/SHA256SUMS.txt](Releases/SHA256SUMS.txt).

### Renderer, compatibility and stability

- **Integrated upstream adaptations:** Selected ImmediatelyFast (2), FerriteCore (3, one disabled by default) and ModernFix (8 across six feature groups) transformations are integrated behind restart-only selection, atomic group toggles, physical-side checks, standalone-mod precedence and an Oculus/Iris upload guard.
- **End fog hardening:** Guards the GLSL fog `smoothstep` when `fogEnd` is not greater than `fogStart`, avoiding undefined behavior on the tested Intel UHD Graphics 730 driver path.
- **Targeted diagnostics:** Adds one-shot per-dimension / shader-toggle fog diagnostics and null-safe render-section counts.
- **Dimension-transition handling:** Prevents a redundant worker-thread restart against the stale world during dimension changes while preserving immediate reload behavior for real shader, pack, profile, render-distance and F3+T changes.
- **Configuration migration and recovery:** Migrates `compilium-settings.dat` from schema v2 to v3. Untouched legacy configurations with all eight optimization switches disabled upgrade to the new defaults; partial explicit user choices are preserved. Corrupt or truncated settings files are preserved and recover safely to defaults with a warning.
- **Compatibility hardening:** Improves EMF detection, clamps video-option slider values, uses locale-independent decimal formatting, and declares known incompatible renderer extensions in mod metadata.

### CAIE and performance telemetry

- Completed 60-sample observation windows can unlock sustained workload shifts immediately; single-frame spikes retain their multi-window protection.
- Stale adaptive-engine veto advisories clear when observations reset.
- Isolated portal, chunk and save spikes remain classified as transient loading instead of collapsing server-predictor confidence.
- The HUD now explains baseline warmup and reports `frames <n>/60` progress.
- Lock-free particle telemetry distinguishes admitted particle spawns from attempted spawns when throttling is active.
- CAIE remains local and deterministic: it uses no LLM, generative AI or external cloud service.

### Validation and scope

- **Offline automated tests:** 545 renderer + 212 core + 10 benchmark-recorder tests = **767 passed**.
- **Manual runtime evidence:** The developer tested the behavior-equivalent `1.1.0-rc.3` candidate in an isolated Overworld session and a 50+ modpack session on Minecraft 1.20.1 / Forge 47.4.32 / Java 17 / Intel UHD Graphics 730, with Oculus 1.8.0 and shaders disabled. The isolated run reported 143–163 FPS across the observed samples, clean CAIE transitions, 20.0 TPS and clean shutdown.
- **Unverified scope:** The supplied manual logs do not establish Nether/End dimension-transition behavior or an active-shaderpack pass. The final `1.1.0` JAR is a zero-functional-code-diff promotion from RC.3 and was not separately gameplay-tested.
- **No universal FPS guarantee:** Results depend on hardware, settings, scenes, mod lists and shaders.

The current stable artifact is the renderer module's **universal bundled JAR**. Do not distribute or install the smaller intermediate core-only JAR.

## Feature highlights

| Rendering | Local intelligence | Diagnostics | Customization |
| --- | --- | --- | --- |
| ![Rendering](Assets/03-Feature-Cards/Compilium-Feature-Rendering.jpg) | ![Intelligence](Assets/03-Feature-Cards/Compilium-Feature-Local-Intelligence.jpg) | ![Performance HUD](Assets/03-Feature-Cards/Compilium-Feature-Performance-HUD.jpg) | ![Customization](Assets/03-Feature-Cards/Compilium-Feature-Customization.jpg) |
| Integrated renderer and graphics controls | Observation-driven adaptive policies | FPS and frame-time diagnostics | Profiles, presets, and safeguards |

## Compatibility & requirements

| Requirement | Supported configuration |
| --- | --- |
| Minecraft | Java Edition 1.20.1 |
| Modloader | Forge 47.x (built and verified against 47.4.32) |
| Java | 17 |
| Environment | Universal Forge package; renderer is client-side |
| Rendering engine | Integrated Embeddium-derived renderer |
| Separate Embeddium installation | Not required |
| Oculus | Optional; shader compatibility may vary |

**Do not install standalone Embeddium or Rubidium alongside Compilium.** The combined build already contains its own renderer. The project also lists Sodium Extras, Chloride and TexTrue's Embeddium Options as incompatible renderer extensions.

Compatibility with other optimization mods, shaders and modpacks may vary. Dedicated-server installation is not required or advertised.

## Installation

1. Install Minecraft 1.20.1 with Forge and Java 17.
2. Remove incompatible renderer mods and extensions from your instance.
3. Download [`compilium-1.1.0.jar`](https://github.com/SoumyajitXD/Compilium/releases/download/v1.1.0/compilium-1.1.0.jar).
4. Place the JAR in your Minecraft instance's `mods` folder.
5. Launch Minecraft and configure Compilium through Video Settings.

**Upgrading?** Remove the previous Compilium JAR before installing a newer version; do not leave multiple Compilium versions in the same instance.

## V1.0.0 — first published stable release

The finalized V1.0.0 binary is available in the [Releases directory](Releases/). The project is no longer in its early-development-only phase.

This release brings together the integrated rendering foundation, adaptive performance engine, configurable graphics controls, performance diagnostics and configuration recovery systems.

The release process included developer-reported manual gameplay testing and offline regression checks. Performance gains are hardware-, workload- and settings-dependent; no universal FPS uplift is promised.

## Frequently asked questions

**Does Compilium replace Embeddium?**  
The combined build includes a modified Embeddium-derived renderer. A separate Embeddium installation is not needed.

**Will Compilium change my graphics quality?**  
Core optimizations aim to preserve visual behavior. Enabled adaptive controls can adjust supported settings according to your preferences and performance goals.

**Will I get more FPS?**  
Compilium is designed to reduce unnecessary work and manage changing workloads. Actual results depend on your system, shaders, render distance, modpack and gameplay conditions.

**Can I include Compilium in a modpack?**  
Yes, subject to the applicable licenses and platform requirements. Check renderer compatibility and test your intended modpack configuration before distribution.

## For developers

The complete published source tree is located in [`Compilium/`](Compilium/).

| Location | Purpose |
| --- | --- |
| [`Compilium/src/`](Compilium/src/) | Core optimization modules and regression tests |
| [`Compilium/genesis-renderer/`](Compilium/genesis-renderer/) | Integrated renderer and combined production mod |
| [`Compilium/neutral-benchmark-recorder/`](Compilium/neutral-benchmark-recorder/) | Separate workload and recording tools |
| [`Compilium/scripts/`](Compilium/scripts/) | Offline validation utilities |
| [`Compilium/docs/`](Compilium/docs/) | Technical documentation |
| [`Assets/`](Assets/) | New identity, banners, feature cards, marketing materials and wallpapers |
| [`Branding/V1.0.0/`](Branding/V1.0.0/) | Historical V1.0.0 artwork |

Use **JDK 17** and the supplied Gradle wrapper. An initial build requires network access to retrieve dependencies and official mappings.

```bash
git clone --branch Forge1.20.1 https://github.com/SoumyajitXD/Compilium.git
cd Compilium/Compilium/genesis-renderer
./gradlew --no-daemon test reobfJar
```

On Windows PowerShell, run the corresponding command from the renderer directory:

```powershell
.\gradlew.bat --no-daemon test reobfJar
```

The combined production artifact is generated in the renderer module's build output. See the [source README](Compilium/README.md) for prerequisites, root regression commands and the pinned Forge/Gradle versions.

## Licensing & credits

Compilium follows a mixed-license architecture. The combined-work license expression is **`Apache-2.0 AND LGPL-3.0-only AND LGPL-3.0-or-later AND MIT`**.

- **Original Compilium code:** Apache License 2.0, copyright © 2026 Soumyajit Biswas.
- **Embeddium-derived renderer and applicable modifications:** GNU LGPL v3.0 only.
- **Additional components:** Their respective licenses and copyright notices.

The root [LICENSE](LICENSE) applies to original Compilium code; it does not relicense third-party components. See the following documents for the governing terms and source provenance:

[Licensing framework](Compilium/LICENSING.md) · [Full license texts](Compilium/LICENSES/) · [Third-party notices](Compilium/THIRD_PARTY_NOTICES.md) · [Source provenance](Compilium/SOURCE_PROVENANCE.md) · [Modification notices](Compilium/MODIFICATIONS.md)

Corresponding source and rebuild materials are provided through the source tree and applicable release distributions. Recipients retain their rights under the governing licenses, including modification and recombination of LGPL-covered components.

Compilium is developed by [**SoumyajitXD**](https://github.com/SoumyajitXD). Credit for the renderer foundation belongs to [Embeddium](https://github.com/FiniteReality/embeddium) and its upstream Rubidium and Sodium contributors. Compilium is an independent project and is not affiliated with or endorsed by Mojang Studios, Microsoft or the upstream development teams.

## Feedback & support

Found a crash, compatibility problem or unexpected performance behavior? [Open a GitHub issue](https://github.com/SoumyajitXD/Compilium/issues) with your Minecraft and Forge versions, mod list, relevant logs, reproduction steps and hardware details. Remove personal information before attaching logs.

---

<div align="center">

**Every frame matters.**

*Intelligent by design. Performance by purpose.*

[Published releases](Releases/) · [New assets](Assets/) · [Source code](Compilium/) · [SoumyajitXD](https://github.com/SoumyajitXD)

</div>
