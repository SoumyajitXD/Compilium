#!/usr/bin/env python3
"""
Permanent offline Forge 47.4.32 artifact dependency & mod-discovery regression suite.

Validates the final reobfuscated distribution JAR's META-INF/mods.toml, Jar-in-Jar
metadata, ServiceLoader providers, and compatibility matrix across client and dedicated
server scenarios without launching Minecraft.

Limitations:
  - Uses Python's stdlib tomllib + a faithful Maven VersionRange evaluator matching
    Forge's ModValidator/DependencyParser semantics.
  - Does not execute ModLauncher, Mixin transformation, or live Forge event dispatch.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import tomllib
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional, Tuple


VERSION_TOKEN_RE = re.compile(r"[0-9]+|[A-Za-z]+")


def _parse_version_parts(version: str) -> Tuple[Tuple[int, object], ...]:
    """Best-effort comparable tuple matching common Forge/Maven version ordering."""
    # Strip build metadata (+...) for ordering comparison
    core = version.split("+", 1)[0]
    parts: List[Tuple[int, object]] = []
    for tok in VERSION_TOKEN_RE.findall(core):
        if tok.isdigit():
            parts.append((1, int(tok)))
        else:
            parts.append((0, tok.lower()))
    return tuple(parts)


def compare_versions(a: str, b: str) -> int:
    pa = _parse_version_parts(a)
    pb = _parse_version_parts(b)
    for i in range(max(len(pa), len(pb))):
        xa = pa[i] if i < len(pa) else (1, 0)
        xb = pb[i] if i < len(pb) else (1, 0)
        if xa[0] != xb[0]:
            return -1 if xa[0] < xb[0] else 1
        if xa[1] != xb[1]:
            return -1 if xa[1] < xb[1] else 1
    return 0


def version_in_range(version: str, spec: str) -> bool:
    """Evaluate a Maven/Forge version range string like '[0.3.31,0.4)' or '(1.6.15,)'."""
    spec = spec.strip()
    if not spec:
        return True
    if spec == "[0.0.0-NOT-COMPATIBLE]":
        return False

    # Single bare version means exact match
    if not (spec.startswith("[") or spec.startswith("(")):
        return compare_versions(version, spec) == 0

    # Support comma-separated unions like "[1.0,2.0),[3.0,)"
    ranges = re.findall(r"[\[\(][^\]\)]*[\]\)]", spec)
    for r in ranges:
        inc_lo = r[0] == "["
        inc_hi = r[-1] == "]"
        body = r[1:-1]
        if "," not in body:
            target = body.strip()
            if inc_lo and inc_hi and compare_versions(version, target) == 0:
                return True
            continue
        lo_s, hi_s = [s.strip() for s in body.split(",", 1)]
        ok = True
        if lo_s:
            c = compare_versions(version, lo_s)
            if (inc_lo and c < 0) or (not inc_lo and c <= 0):
                ok = False
        if ok and hi_s:
            c = compare_versions(version, hi_s)
            if (inc_hi and c > 0) or (not inc_hi and c >= 0):
                ok = False
        if ok:
            return True
    return False


@dataclass
class JarModInfo:
    path: Path
    sha256: str
    size: int
    mods: Dict[str, Dict] = field(default_factory=dict)
    dependencies: Dict[str, List[Dict]] = field(default_factory=dict)
    services: Dict[str, List[str]] = field(default_factory=dict)
    has_embeddium_mixins: bool = False
    has_access_transformer: bool = False
    has_jarjar: bool = False
    client_side_only: bool = False
    logo_files_missing: List[str] = field(default_factory=list)


def inspect_jar(jar_path: Path) -> JarModInfo:
    data = jar_path.read_bytes()
    info = JarModInfo(
        path=jar_path,
        sha256=hashlib.sha256(data).hexdigest(),
        size=len(data),
    )
    with zipfile.ZipFile(jar_path, "r") as zf:
        names = set(zf.namelist())
        if "META-INF/mods.toml" not in names:
            raise ValueError(f"{jar_path} is missing META-INF/mods.toml")
        toml_data = tomllib.loads(zf.read("META-INF/mods.toml").decode("utf-8"))
        info.client_side_only = bool(toml_data.get("clientSideOnly", False))
        for m in toml_data.get("mods", []):
            mid = m["modId"]
            info.mods[mid] = m
            logo = m.get("logoFile")
            if logo and logo not in names:
                info.logo_files_missing.append(f"{mid}:{logo}")
        for owner, deps in toml_data.get("dependencies", {}).items():
            info.dependencies[owner] = list(deps)
        for n in sorted(names):
            if n.startswith("META-INF/services/") and not n.endswith("/"):
                lines = [
                    ln.strip()
                    for ln in zf.read(n).decode("utf-8", errors="replace").splitlines()
                    if ln.strip() and not ln.strip().startswith("#")
                ]
                info.services[n] = lines
        info.has_embeddium_mixins = "embeddium.mixins.json" in names
        info.has_access_transformer = "META-INF/accesstransformer.cfg" in names
        info.has_jarjar = "META-INF/jarjar/metadata.json" in names
    return info


def evaluate_scenario(
    info: JarModInfo,
    side: str,
    external_mods: Dict[str, str],
) -> Dict:
    """
    Evaluate Forge-like duplicate-mod and dependency-closure checks for a scenario.
    side: 'CLIENT' or 'SERVER'
    external_mods: mapping of modId -> version installed alongside the JAR
    """
    errors: List[str] = []
    warnings: List[str] = []

    # 1. Duplicate modId detection (Forge UniqueModListBuilder)
    for mid in info.mods:
        if mid in external_mods:
            errors.append(
                f"Duplicate modId '{mid}': provided internally by {info.path.name} "
                f"({info.mods[mid].get('version')}) and externally ({external_mods[mid]})"
            )

    # Combined installed mod universe
    installed: Dict[str, str] = {"minecraft": "1.20.1", "forge": "47.4.32"}
    installed.update(external_mods)
    for mid, meta in info.mods.items():
        installed.setdefault(mid, str(meta.get("version", "")))

    # 2. Dependency evaluation
    for owner, deps in info.dependencies.items():
        for dep in deps:
            dep_id = dep["modId"]
            mandatory = bool(dep.get("mandatory", False))
            dep_side = str(dep.get("side", "BOTH")).upper()
            vrange = str(dep.get("versionRange", ""))

            if dep_side != "BOTH" and dep_side != side.upper():
                continue

            present_ver: Optional[str] = installed.get(dep_id)
            if present_ver is None:
                if mandatory:
                    errors.append(
                        f"Missing mandatory dependency '{dep_id}' {vrange} requested by '{owner}'"
                    )
                continue

            if not version_in_range(present_ver, vrange):
                if mandatory:
                    errors.append(
                        f"Unsupported mandatory dependency '{dep_id}' requested by '{owner}': "
                        f"expected {vrange}, found {present_ver}"
                    )
                else:
                    # Forge rejects incompatible optional mods when present and outside versionRange
                    errors.append(
                        f"Incompatible optional dependency '{dep_id}' requested by '{owner}': "
                        f"expected {vrange}, found {present_ver}"
                    )

    # 3. Dedicated server client-only metadata warning
    if side.upper() == "SERVER" and info.client_side_only:
        warnings.append("JAR declares clientSideOnly=true; skipped on dedicated server")

    return {
        "side": side.upper(),
        "external_mods": external_mods,
        "status": "PASS" if not errors else "FAIL",
        "errors": errors,
        "warnings": warnings,
    }


def run_matrix(jar_path: Path) -> Dict:
    info = inspect_jar(jar_path)
    test_services = [
        f"{svc} -> {prov}"
        for svc, provs in info.services.items()
        for prov in provs
        if "gametest" in prov.lower() or ".Test" in prov
    ]

    scenarios = {
        "client_alone": evaluate_scenario(info, "CLIENT", {}),
        "client_plus_oculus_1_8_0": evaluate_scenario(info, "CLIENT", {"oculus": "1.8.0"}),
        "client_plus_oculus_and_tl_skin_cape": evaluate_scenario(
            info, "CLIENT", {"oculus": "1.8.0", "tlskincape": "1.32"}
        ),
        "dedicated_server_alone": evaluate_scenario(info, "SERVER", {}),
        "client_plus_standalone_embeddium": evaluate_scenario(
            info, "CLIENT", {"embeddium": "0.3.31+mc1.20.1"}
        ),
        "client_plus_standalone_rubidium": evaluate_scenario(
            info, "CLIENT", {"rubidium": "0.7.1"}
        ),
        "client_plus_external_sodiumextras": evaluate_scenario(
            info, "CLIENT", {"sodiumextras": "1.0.6"}
        ),
        "client_plus_external_embeddium_extra": evaluate_scenario(
            info, "CLIENT", {"embeddium_extra": "0.5.4.3"}
        ),
        "client_plus_external_rubidium_extra": evaluate_scenario(
            info, "CLIENT", {"rubidium_extra": "0.5.4"}
        ),
        "client_plus_external_chloride": evaluate_scenario(
            info, "CLIENT", {"chloride": "1.7.0"}
        ),
        "client_plus_external_textrues": evaluate_scenario(
            info, "CLIENT", {"textrues_embeddium_options": "0.1.5"}
        ),
    }

    return {
        "jar": str(jar_path),
        "sha256": info.sha256,
        "size": info.size,
        "declared_mods": {k: v.get("version") for k, v in info.mods.items()},
        "has_embeddium_mixins": info.has_embeddium_mixins,
        "has_access_transformer": info.has_access_transformer,
        "has_jarjar": info.has_jarjar,
        "logo_files_missing": info.logo_files_missing,
        "test_only_services": test_services,
        "scenarios": scenarios,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify Forge JAR dependency closure offline.")
    parser.add_argument("jar", type=Path, help="Path to distribution JAR")
    parser.add_argument("--json", type=Path, default=None, help="Optional JSON output path")
    parser.add_argument(
        "--expect-fail-missing-embeddium",
        action="store_true",
        help="Expect client_alone to fail with missing mandatory 'embeddium' (for Dev.1 regression check)",
    )
    args = parser.parse_args()

    result = run_matrix(args.jar)
    if args.json:
        args.json.write_text(json.dumps(result, indent=2), encoding="utf-8")

    print(f"JAR: {result['jar']}")
    print(f"Size: {result['size']} bytes | SHA-256: {result['sha256']}")
    print(f"Declared mods: {result['declared_mods']}")
    print(
        f"embeddium.mixins.json={result['has_embeddium_mixins']} | "
        f"accesstransformer={result['has_access_transformer']} | "
        f"jarjar={result['has_jarjar']}"
    )
    print(f"Missing logos: {result['logo_files_missing']}")
    print(f"Test-only ServiceLoader providers: {result['test_only_services']}")
    for name, s in result["scenarios"].items():
        err = f" ({'; '.join(s['errors'])})" if s["errors"] else ""
        print(f"  [{s['status']}] {name}{err}")

    if args.expect_fail_missing_embeddium:
        c = result["scenarios"]["client_alone"]
        ok = c["status"] == "FAIL" and any("embeddium" in e for e in c["errors"])
        print(f"REGRESSION CHECK (expect missing embeddium): {'PASS' if ok else 'FAIL'}")
        return 0 if ok else 1

    expected_pass = [
        "client_alone",
        "client_plus_oculus_1_8_0",
        "client_plus_oculus_and_tl_skin_cape",
        "dedicated_server_alone",
    ]
    expected_conflict = [
        "client_plus_standalone_embeddium",
        "client_plus_standalone_rubidium",
        "client_plus_external_sodiumextras",
        "client_plus_external_embeddium_extra",
        "client_plus_external_rubidium_extra",
        "client_plus_external_chloride",
        "client_plus_external_textrues",
    ]
    ok = True
    for k in expected_pass:
        if result["scenarios"][k]["status"] != "PASS":
            ok = False
    for k in expected_conflict:
        if result["scenarios"][k]["status"] != "FAIL":
            ok = False
    if result["logo_files_missing"] or result["test_only_services"]:
        ok = False
    print(f"OVERALL: {'PASS' if ok else 'FAIL'}")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
