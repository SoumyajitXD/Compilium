"""Unit tests for the permanent Forge artifact dependency regression harness."""
from pathlib import Path
import sys

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from verify_artifact_dependencies import compare_versions, run_matrix, version_in_range


def test_version_range_evaluation():
    assert version_in_range("0.3.31+mc1.20.1", "[0.3.31,0.4)")
    assert not version_in_range("0.4.0", "[0.3.31,0.4)")
    assert version_in_range("1.8.0", "(1.6.15,)")
    assert not version_in_range("1.6.15", "(1.6.15,)")
    assert version_in_range("47.4.32", "[47,)")
    assert version_in_range("1.20.1", "[1.20.1,1.21)")
    assert not version_in_range("1.0.0", "[0.0.0-NOT-COMPATIBLE]")
    assert compare_versions("1.20.1", "1.21") < 0


def test_crashed_dev1_jar_fails_missing_embeddium_if_present():
    crashed_jar = Path(
        r"C:\Users\acebi\AppData\Roaming\.minecraft\versions\Forge1.20.1\mods\compilium-1.1.0-dev.1.jar"
    )
    if not crashed_jar.exists():
        return
    res = run_matrix(crashed_jar)
    assert res["sha256"] == "a59f599726fa697f5a021a6ae7068c81df2b4cb1ceec0ccd815ed22569a6f04d"
    assert res["has_embeddium_mixins"] is False
    assert "embeddium" not in res["declared_mods"]
    client = res["scenarios"]["client_alone"]
    assert client["status"] == "FAIL"
    assert any("embeddium" in e for e in client["errors"])
