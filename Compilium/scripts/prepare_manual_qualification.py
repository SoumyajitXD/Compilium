"""Prepare isolated Compilium dev.8 manual qualification configuration presets.

Does not launch Minecraft or modify personal Minecraft installations or worlds.
"""

from __future__ import annotations

import argparse
from pathlib import Path

BASE_HEADER = """# Compilium dev.8 Manual Qualification Preset (isolated)
[general]
\tdevelopmentDiagnostics = {dev_diag}
\tprofile = "{profile}"
\toverlay = {overlay}

[optimization]
\tskipEmptyParticleBuckets = {skip_empty}
\tparticleProviderCache = {provider_cache}
\tentityCullingNoAlloc = {entity_cull}
\tblockEntityDistanceNoAlloc = {be_dist}
\tfontWidthCache = {font_cache}
\tstringSplitterWidthNoAlloc = {str_width}
\tstringSplitterExtendedNoAlloc = {str_ext}
\tentityNameTagNoAlloc = {nametag}

[adaptive]
\tenabled = {adaptive_enabled}
\ttargetFps = {target_fps}
\tpersistLearning = {persist}
\tallowExploration = {explore}
\tallowDiagnosticThrottling = {diag_throttle}
\tallowAmbientParticles = {allow_particles}
\tallowEntityDistance = {allow_entity_dist}
\tallowCloudDistance = {allow_cloud}
\tallowSectionDistance = {allow_section}
\tallowEntityShadows = {allow_shadows}
\tallowBlockEntityDistance = {allow_be}
\tallowTextureAnimations = {allow_tex}
\tallowAmbientTicks = {allow_ambient}
"""


def build_presets() -> dict[str, dict[str, object]]:
    base = {
        "dev_diag": "false",
        "profile": "BALANCED",
        "overlay": "false",
        "skip_empty": "false",
        "provider_cache": "false",
        "entity_cull": "false",
        "be_dist": "false",
        "font_cache": "false",
        "str_width": "false",
        "str_ext": "false",
        "nametag": "false",
        "adaptive_enabled": "false",
        "target_fps": 60,
        "persist": "false",
        "explore": "true",
        "diag_throttle": "false",
        "allow_particles": "false",
        "allow_entity_dist": "false",
        "allow_cloud": "false",
        "allow_section": "false",
        "allow_shadows": "false",
        "allow_be": "false",
        "allow_tex": "false",
        "allow_ambient": "false",
    }

    presets: dict[str, dict[str, object]] = {}
    presets["01_baseline_disabled.toml"] = dict(base)
    presets["02_dev8_conservative.toml"] = {
        **base,
        "dev_diag": "true",
        "profile": "CONSERVATIVE",
        "overlay": "true",
        "adaptive_enabled": "true",
        "target_fps": 45,
    }
    presets["03_combined_core_optimizations.toml"] = {
        **base,
        "dev_diag": "true",
        "skip_empty": "true",
        "provider_cache": "true",
        "entity_cull": "true",
        "be_dist": "true",
        "font_cache": "true",
        "str_width": "true",
        "str_ext": "true",
        "nametag": "true",
    }
    presets["04_combined_authorized.toml"] = {
        **presets["03_combined_core_optimizations.toml"],
        "overlay": "true",
        "adaptive_enabled": "true",
        "persist": "true",
        "diag_throttle": "true",
        "allow_particles": "true",
        "allow_entity_dist": "true",
        "allow_cloud": "true",
        "allow_shadows": "true",
        "allow_be": "true",
        "allow_tex": "true",
        "allow_ambient": "true",
    }
    presets["05_full_compatibility_stack.toml"] = dict(presets["04_combined_authorized.toml"])

    core_flags = [
        ("skip_empty", "skipEmptyParticleBuckets"),
        ("provider_cache", "particleProviderCache"),
        ("entity_cull", "entityCullingNoAlloc"),
        ("be_dist", "blockEntityDistanceNoAlloc"),
        ("font_cache", "fontWidthCache"),
        ("str_width", "stringSplitterWidthNoAlloc"),
        ("str_ext", "stringSplitterExtendedNoAlloc"),
        ("nametag", "entityNameTagNoAlloc"),
    ]
    for key, label in core_flags:
        presets[f"core_{label}.toml"] = {**base, "dev_diag": "true", key: "true"}

    adaptive_flags = [
        ("allow_particles", "allowAmbientParticles"),
        ("allow_entity_dist", "allowEntityDistance"),
        ("allow_cloud", "allowCloudDistance"),
        ("allow_shadows", "allowEntityShadows"),
        ("allow_be", "allowBlockEntityDistance"),
        ("allow_tex", "allowTextureAnimations"),
        ("allow_ambient", "allowAmbientTicks"),
        ("allow_section", "allowSectionDistance"),
    ]
    for key, label in adaptive_flags:
        presets[f"adaptive_{label}.toml"] = {
            **base,
            "dev_diag": "true",
            "overlay": "true",
            "adaptive_enabled": "true",
            key: "true",
        }

    return presets


def write_presets(output_dir: Path) -> list[Path]:
    output_dir.mkdir(parents=True, exist_ok=True)
    written: list[Path] = []
    for filename, values in build_presets().items():
        target = output_dir / filename
        target.write_text(BASE_HEADER.format(**values), encoding="utf-8")
        written.append(target)
    return written


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate isolated Compilium dev.8 manual qualification configs.")
    parser.add_argument("--output", type=Path, default=Path("build/manual-qualification-configs"))
    args = parser.parse_args()
    written = write_presets(args.output)
    print(f"Generated {len(written)} isolated qualification presets in {args.output}")


if __name__ == "__main__":
    main()
