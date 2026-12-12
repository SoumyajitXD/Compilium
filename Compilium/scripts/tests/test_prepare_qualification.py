from pathlib import Path
from scripts.prepare_manual_qualification import build_presets, write_presets


def test_presets_cover_all_core_and_adaptive_ablations(tmp_path: Path) -> None:
    presets = build_presets()
    assert "01_baseline_disabled.toml" in presets
    assert "02_dev8_conservative.toml" in presets
    assert "03_combined_core_optimizations.toml" in presets
    assert "04_combined_authorized.toml" in presets
    assert "05_full_compatibility_stack.toml" in presets
    assert len(presets) == 21

    written = write_presets(tmp_path)
    assert len(written) == 21
    baseline = (tmp_path / "01_baseline_disabled.toml").read_text(encoding="utf-8")
    assert "enabled = false" in baseline
    assert "skipEmptyParticleBuckets = false" in baseline
    assert "particleLightPositionCache" not in baseline
