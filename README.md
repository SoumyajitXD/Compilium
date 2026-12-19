<div align="center">

<img src="Assets/02-Project-Banners/Compilium-GitHub-Header.jpg" alt="Compilium — intelligent Minecraft performance optimization" width="100%">

# Compilium

**Intelligent optimization. Efficient rendering. Smoother gameplay.**

![Published release](https://img.shields.io/badge/Published-1.0.0-22c55e?style=flat-square)
![Upcoming update](https://img.shields.io/badge/Upcoming-1.0.2-6366f1?style=flat-square)
![Minecraft](https://img.shields.io/badge/Minecraft-1.20.1-568b3e?style=flat-square)
![Forge](https://img.shields.io/badge/Modloader-Forge-d49b50?style=flat-square)
![Java](https://img.shields.io/badge/Java-17-e76f00?style=flat-square)
![Environment](https://img.shields.io/badge/Environment-Client-2563eb?style=flat-square)
![License](https://img.shields.io/badge/License-Apache_2.0_%2B_LGPL_3.0-64748b?style=flat-square)

[**Download published V1.0.0**](https://github.com/SoumyajitXD/Compilium/raw/Forge1.20.1/Releases/compilium-1.0.0.jar) · [CurseForge](https://www.curseforge.com/minecraft/mc-mods/compilium) · [Source code](Compilium/) · [Report an issue](https://github.com/SoumyajitXD/Compilium/issues) · [Licensing](Compilium/LICENSING.md)

<img src="Assets/01-Core-Identity/Compilium-Logo-Minimal.jpg" alt="New Compilium minimal logo" width="120">

</div>

---

## Performance, engineered.

Compilium is an open-source, client-side performance and rendering mod for **Minecraft Java Edition 1.20.1 on Forge**. It combines an integrated Embeddium-derived renderer, lightweight core optimizations, adaptive performance policies and advanced graphics controls in one mod.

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

## V1.0.2 — intelligence refined, identity refreshed

![Performance and efficiency](Assets/04-Description-Sections/Compilium-Section-Performance.jpg)

**V1.0.2 is the upcoming cumulative update following published V1.0.0.** It brings together improvements developed during the unreleased V1.0.1 cycle and a refreshed identity. The release artifact is **not yet available in this repository's Releases directory**.

### Adaptive intelligence improvements

- Improved observation collection under very low frame rates, including 5–10 FPS, using bounded collection windows and a fixed valid-observation requirement.
- Reduced CAIE allocation and feature-extraction overhead.
- Aligned bottleneck classification and observation analysis with the user's configured FPS target.
- Scaled activity thresholds to elapsed observation time for more consistent workload classification.
- Refined adaptive runtime interruption, suspension, recovery, and warm-up behavior.
- Improved handling of prolonged frame stalls and expired observation evidence.

### Updated visual identity

![Compilium visual identity](Assets/01-Core-Identity/Compilium-Brand-Lockup.jpg)

The updated identity features the [minimal Compilium logo](Assets/01-Core-Identity/Compilium-Logo-Minimal.jpg) and new [project banners, feature artwork, and promotional assets](Assets/).

### Validation and release status

The V1.0.1 development foundation has undergone offline validation and developer-led manual gameplay testing, including gameplay with and without shaders and demanding workloads. **The final V1.0.2 binary and its in-game logo integration require separate verification before publication.** No fixed FPS increase is promised.

## Feature highlights

| Rendering | Local intelligence | Diagnostics | Customization |
| --- | --- | --- | --- |
| ![Rendering](Assets/03-Feature-Cards/Compilium-Feature-Rendering.jpg) | ![Intelligence](Assets/03-Feature-Cards/Compilium-Feature-Local-Intelligence.jpg) | ![Performance HUD](Assets/03-Feature-Cards/Compilium-Feature-Performance-HUD.jpg) | ![Customization](Assets/03-Feature-Cards/Compilium-Feature-Customization.jpg) |
| Integrated renderer and graphics controls | Observation-driven adaptive policies | FPS and frame-time diagnostics | Profiles, presets, and safeguards |

## Compatibility & requirements

| Requirement | Supported configuration |
| --- | --- |
| Minecraft | Java Edition 1.20.1 |
| Modloader | Forge 47.x |
| Java | 17 |
| Environment | Client-side |
| Rendering engine | Integrated Embeddium-derived renderer |
| Separate Embeddium installation | Not required |
| Oculus | Optional; shader compatibility may vary |

**Do not install standalone Embeddium or Rubidium alongside Compilium.** The combined build already contains its own renderer. The project also lists Sodium Extras, Chloride and TexTrue's Embeddium Options as incompatible renderer extensions.

Compatibility with other optimization mods, shaders and modpacks may vary. Dedicated-server installation is not required or advertised.

## Installation

1. Install Minecraft 1.20.1 with Forge and Java 17.
2. Remove incompatible renderer mods and extensions from your instance.
3. Download [`compilium-1.0.0.jar`](https://github.com/SoumyajitXD/Compilium/raw/Forge1.20.1/Releases/compilium-1.0.0.jar).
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

Compilium follows a mixed-license architecture. The principal combined-work license expression is **`Apache-2.0 AND LGPL-3.0-only`**.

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
