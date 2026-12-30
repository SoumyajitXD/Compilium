"""Standalone bytecode and artifact verifier for Compilium Dev.3 (and baseline Dev.2) JARs.

Uses pure Python stdlib and parses JVM .class constant pools directly to verify:
  - SHA-256, ZIP CRC integrity, duplicate entries (exact & case-insensitive)
  - Java 17 classfile major version (<= 61)
  - META-INF/mods.toml validity, unexpanded tokens, version, side declarations
  - Manifest MixinConfigs, refmap presence and mixin coverage
  - Absence of unintended benchmark/JMH/historical/nested JAR artifacts
  - Dedicated-server bytecode class-reference hazard scan across common packages
  - Required license files and Guava bridge (.class_manual / googleimpl) layout

Usage:
    python scripts/verify_dev3_artifact.py <path-to-jar> [--expected-version 1.1.0-dev.3] [--json <out.json>]
"""
from __future__ import annotations

import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import struct
import tomllib
from typing import Any
from zipfile import BadZipFile, ZipFile

EXPECTED_MIXIN_CONFIGS = [
    "embeddium.mixins.json",
    "compilium.mixins.json",
    "compilium.ferritecore.mixins.json",
    "compilium.immediatelyfast.mixins.json",
    "compilium.modernfix.mixins.json",
]

REQUIRED_LICENSE_FILES = [
    "COPYING",
    "COPYING.LESSER",
    "COMPILIUM-LICENSE",
    "COMPILIUM-THIRD-PARTY-NOTICES.md",
]

CLIENT_CLASS_PREFIXES = (
    "net/minecraft/client/",
    "net/minecraftforge/client/",
    "org/lwjgl/",
    "com/mojang/blaze3d/",
)

UNINTENDED_PREFIXES = (
    "com/soumyajit/compilium/benchmark/",
    "com/soumyajit/compilium/jmh/",
    "org/openjdk/jmh/",
    "neutralbenchmark",
)

ALLOWED_NESTED_JAR_PREFIXES = (
    "META-INF/jarjar/mixinextras-forge-",
)

# Packages considered common / potentially loaded on a dedicated server.
COMMON_PACKAGE_PREFIXES = (
    "com/soumyajit/compilium/Compilium",
    "com/soumyajit/compilium/config/",
    "com/soumyajit/compilium/compatibility/",
    "com/soumyajit/compilium/server/",
    "com/soumyajit/compilium/ml/",
    "com/soumyajit/compilium/ferritecore/",
    "com/soumyajit/compilium/upstream/modernfix/",
)

# Sub-packages explicitly client-only inside mixed packages above.
COMMON_SCAN_EXCLUSIONS = (
    "com/soumyajit/compilium/ferritecore/mixin/mrl/",
    "com/soumyajit/compilium/ferritecore/mixin/modelsides/",
    "com/soumyajit/compilium/ferritecore/mixin/predicates/",
    "com/soumyajit/compilium/ferritecore/mixin/dedupbakedquad/",
    "com/soumyajit/compilium/ferritecore/mixin/dedupmultipart/",
    "com/soumyajit/compilium/upstream/modernfix/client/",
)


def parse_manifest(raw: bytes) -> dict[str, str]:
    text = raw.decode("utf-8", errors="replace")
    # Unfold RFC-style continuation lines starting with a single space
    unfolded_lines: list[str] = []
    for line in text.splitlines():
        if line.startswith(" ") and unfolded_lines:
            unfolded_lines[-1] += line[1:]
        else:
            unfolded_lines.append(line)
    attrs: dict[str, str] = {}
    for line in unfolded_lines:
        if not line.strip():
            break  # Main section only
        if ":" in line:
            k, v = line.split(":", 1)
            attrs[k.strip()] = v.strip()
    return attrs


def parse_classfile(data: bytes) -> dict[str, Any]:
    """Parse JVM .class header and constant pool to extract major version, class refs, and utf8 refs."""
    if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
        raise ValueError("Invalid JVM class magic bytes")
    minor, major, cp_count = struct.unpack(">HHH", data[4:10])
    pos = 10
    utf8: dict[int, str] = {}
    class_indices: list[int] = []
    idx = 1
    while idx < cp_count:
        if pos >= len(data):
            raise ValueError("Truncated constant pool")
        tag = data[pos]
        pos += 1
        if tag == 1:  # Utf8
            length = struct.unpack(">H", data[pos : pos + 2])[0]
            pos += 2
            utf8[idx] = data[pos : pos + length].decode("utf-8", errors="replace")
            pos += length
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):  # 4-byte entries
            pos += 4
        elif tag in (5, 6):  # Long, Double (8 bytes, takes 2 slots)
            pos += 8
            idx += 1
        elif tag == 7:  # Class
            name_idx = struct.unpack(">H", data[pos : pos + 2])[0]
            pos += 2
            class_indices.append(name_idx)
        elif tag in (8, 16, 19, 20):  # String, MethodType, Module, Package
            pos += 2
        elif tag == 15:  # MethodHandle
            pos += 3
        else:
            raise ValueError(f"Unknown constant pool tag {tag} at entry {idx}")
        idx += 1

    referenced_classes = sorted({utf8.get(i, "") for i in class_indices if i in utf8})
    # Also scan Utf8 descriptors for client class names (catches method/field descriptors & annotations)
    descriptor_refs = sorted({
        val for val in utf8.values()
        if any(p in val for p in CLIENT_CLASS_PREFIXES)
    })
    has_only_in = any("Lnet/minecraftforge/api/distmarker/OnlyIn;" in v for v in utf8.values())
    return {
        "minor": minor,
        "major": major,
        "referenced_classes": referenced_classes,
        "client_class_refs": [c for c in referenced_classes if c.startswith(CLIENT_CLASS_PREFIXES)],
        "client_descriptor_refs": descriptor_refs,
        "has_only_in_annotation": has_only_in,
    }


def is_common_candidate(entry_name: str, common_mixin_classes: set[str], client_mixin_classes: set[str]) -> bool:
    if not (entry_name.endswith(".class") or entry_name.endswith(".class_manual")):
        return False
    norm = entry_name[:-len(".class_manual")] if entry_name.endswith(".class_manual") else entry_name[:-len(".class")]
    if norm in common_mixin_classes:
        return True
    if norm in client_mixin_classes:
        return False
    if any(norm.startswith(exc.rstrip("/")) for exc in COMMON_SCAN_EXCLUSIONS):
        return False
    if entry_name.startswith("googleaccess/") or "googleimpl" in entry_name.lower():
        return True
    return any(norm.startswith(pref) for pref in COMMON_PACKAGE_PREFIXES)


def verify_jar(jar_path: Path, expected_version: str = "1.1.0-dev.3") -> dict[str, Any]:
    if not jar_path.is_file():
        raise FileNotFoundError(f"JAR not found: {jar_path}")

    raw_bytes = jar_path.read_bytes()
    sha256 = hashlib.sha256(raw_bytes).hexdigest()
    issues: list[str] = []
    warnings: list[str] = []

    with ZipFile(jar_path, "r") as zf:
        crc_bad = zf.testzip()
        if crc_bad is not None:
            issues.append(f"ZIP CRC failure on entry: {crc_bad}")

        infos = zf.infolist()
        names = [info.filename for info in infos]
        name_counts = Counter(names)
        exact_dups = sorted(n for n, c in name_counts.items() if c > 1)
        if exact_dups:
            issues.append(f"Duplicate exact ZIP entries ({len(exact_dups)}): {exact_dups[:10]}")

        ci_map: dict[str, list[str]] = {}
        for n in set(names):
            ci_map.setdefault(n.casefold(), []).append(n)
        ci_dups = sorted(v for v in ci_map.values() if len(v) > 1)
        if ci_dups:
            issues.append(f"Case-insensitive ZIP collisions ({len(ci_dups)}): {ci_dups[:10]}")

        name_set = set(names)

        # Unintended artifacts
        unintended = [
            n for n in names
            if any(tok in n for tok in UNINTENDED_PREFIXES)
        ]
        nested_jars = [n for n in names if n.endswith(".jar")]
        unexpected_jars = [
            n for n in nested_jars
            if not any(n.startswith(p) for p in ALLOWED_NESTED_JAR_PREFIXES)
        ]
        if unintended:
            issues.append(f"Unintended benchmark/JMH entries: {unintended[:10]}")
        if unexpected_jars:
            issues.append(f"Unexpected nested JARs: {unexpected_jars}")

        # META-INF/mods.toml
        mods_toml_info: dict[str, Any] = {}
        if "META-INF/mods.toml" not in name_set:
            issues.append("Missing META-INF/mods.toml")
        else:
            toml_text = zf.read("META-INF/mods.toml").decode("utf-8", errors="replace")
            has_unexpanded = "${" in toml_text
            if has_unexpanded:
                issues.append("META-INF/mods.toml contains unexpanded ${...} tokens")
            try:
                parsed_toml = tomllib.loads(toml_text)
                mods = parsed_toml.get("mods", [])
                deps = parsed_toml.get("dependencies", {})
                mods_summary = [
                    {
                        "modId": m.get("modId"),
                        "version": m.get("version"),
                        "displayName": m.get("displayName"),
                        "logoFile": m.get("logoFile"),
                    }
                    for m in mods if isinstance(m, dict)
                ]
                mods_toml_info = {
                    "unexpanded_tokens": has_unexpanded,
                    "displayTest": parsed_toml.get("displayTest"),
                    "mods": mods_summary,
                    "dependencies": deps,
                }
                comp_mod = next((m for m in mods_summary if m["modId"] == "compilium"), None)
                if comp_mod is None:
                    issues.append("META-INF/mods.toml missing modId 'compilium'")
                elif comp_mod["version"] != expected_version:
                    issues.append(
                        f"META-INF/mods.toml compilium version mismatch: actual={comp_mod['version']!r}, expected={expected_version!r}"
                    )
                for m in mods_summary:
                    if m["modId"] != "compilium" and m["version"] != expected_version:
                        warnings.append(
                            f"Secondary modId {m['modId']!r} version is {m['version']!r} (expected {expected_version!r})"
                        )
            except tomllib.TOMLDecodeError as exc:
                issues.append(f"META-INF/mods.toml parse error: {exc}")

        # Manifest & MixinConfigs
        manifest_info: dict[str, Any] = {}
        common_mixin_classes: set[str] = set()
        client_mixin_classes: set[str] = set()
        if "META-INF/MANIFEST.MF" not in name_set:
            issues.append("Missing META-INF/MANIFEST.MF")
        else:
            attrs = parse_manifest(zf.read("META-INF/MANIFEST.MF"))
            impl_ver = attrs.get("Implementation-Version")
            if impl_ver != expected_version:
                issues.append(f"MANIFEST Implementation-Version mismatch: actual={impl_ver!r}, expected={expected_version!r}")
            raw_cfgs = attrs.get("MixinConfigs", "")
            declared_cfgs = [c.strip() for c in raw_cfgs.split(",") if c.strip()]
            missing_cfgs = [c for c in EXPECTED_MIXIN_CONFIGS if c not in declared_cfgs]
            if missing_cfgs:
                warnings.append(f"Manifest MixinConfigs missing expected configs: {missing_cfgs}")

            cfg_reports: list[dict[str, Any]] = []
            refmap_cache: dict[str, dict[str, Any]] = {}
            for cfg_name in declared_cfgs:
                if cfg_name not in name_set:
                    issues.append(f"Declared MixinConfig missing from JAR: {cfg_name}")
                    cfg_reports.append({"config": cfg_name, "present": False})
                    continue
                cfg = json.loads(zf.read(cfg_name).decode("utf-8"))
                pkg = cfg.get("package", "").replace(".", "/")
                refmap_name = cfg.get("refmap")
                refmap_exists = bool(refmap_name and refmap_name in name_set)
                if refmap_name and not refmap_exists:
                    issues.append(f"{cfg_name} references missing refmap: {refmap_name}")
                if refmap_exists and refmap_name not in refmap_cache:
                    refmap_cache[refmap_name] = json.loads(zf.read(refmap_name).decode("utf-8"))
                rm_mappings = refmap_cache.get(refmap_name, {}).get("mappings", {}) if refmap_name else {}

                declared_entries = []
                for side_key in ("mixins", "client", "server"):
                    for short in cfg.get(side_key, []):
                        internal = f"{pkg}/{short.replace('.', '/')}"
                        declared_entries.append((side_key, internal))
                        if side_key in ("mixins", "server"):
                            common_mixin_classes.add(internal)
                        else:
                            client_mixin_classes.add(internal)

                missing_classes = [i for _, i in declared_entries if f"{i}.class" not in name_set]
                if missing_classes:
                    issues.append(f"{cfg_name} has missing mixin classes in JAR: {missing_classes}")
                mapped_count = sum(
                    1 for _, i in declared_entries
                    if i in rm_mappings or i.replace("/", ".") in rm_mappings
                )
                dynamic_classes = []
                if cfg_name == "embeddium.mixins.json" and not declared_entries:
                    dynamic_classes = [
                        n for n in names
                        if n.endswith(".class")
                        and n.startswith(f"{pkg}/")
                        and "/" in n[len(f"{pkg}/"):]
                    ]
                cfg_reports.append({
                    "config": cfg_name,
                    "present": True,
                    "refmap": refmap_name,
                    "refmap_exists": refmap_exists,
                    "declared_count": len(declared_entries),
                    "refmap_mapped_count": mapped_count,
                    "missing_classes": missing_classes,
                    "dynamic_class_count": len(dynamic_classes),
                })

            manifest_info = {
                "Implementation-Version": impl_ver,
                "MixinConfigs": declared_cfgs,
                "configs": cfg_reports,
            }

        # License check
        missing_licenses = [lf for lf in REQUIRED_LICENSE_FILES if lf not in name_set]
        if missing_licenses:
            issues.append(f"Missing root license files: {missing_licenses}")
        license_dir_files = sorted(n for n in names if n.startswith("licenses/") or n.startswith("META-INF/licenses/") or n.startswith("LICENSE-"))
        if not any("FerriteCore" in n for n in license_dir_files):
            warnings.append("No FerriteCore license file found in JAR")
        if not any("ImmediatelyFast" in n for n in license_dir_files):
            warnings.append("No ImmediatelyFast license file found in JAR")
        if not any("ModernFix" in n for n in license_dir_files):
            warnings.append("No ModernFix license file found in JAR")

        # Guava bridge layout check
        googleaccess_manual = sorted(n for n in names if n.startswith("googleaccess/") and n.endswith(".class_manual"))
        googleaccess_raw = sorted(n for n in names if n.startswith("googleaccess/") and n.endswith(".class"))
        googleimpl_classes = sorted(n for n in names if "googleimpl" in n.lower() and n.endswith(".class"))
        # Also detect actual googleimpl package path (e.g. malte0811/ferritecore/impl/...)
        ferrite_impl_classes = sorted(n for n in names if n.startswith("malte0811/") and n.endswith(".class"))
        if googleaccess_raw:
            issues.append(f"Raw .class files found under googleaccess/ (ModLauncher scan hazard!): {googleaccess_raw}")

        # Bytecode scan: classfile major version + dedicated-server hazards
        major_versions: Counter[int] = Counter()
        bad_versions: list[dict[str, Any]] = []
        parse_errors: list[str] = []
        common_scanned = 0
        common_hazards: list[dict[str, Any]] = []
        all_class_count = 0

        for n in names:
            if not (n.endswith(".class") or n.endswith(".class_manual")):
                continue
            all_class_count += 1
            try:
                info = parse_classfile(zf.read(n))
            except ValueError as exc:
                parse_errors.append(f"{n}: {exc}")
                continue
            major_versions[info["major"]] += 1
            if info["major"] > 61:
                bad_versions.append({"entry": n, "major": info["major"]})

            if is_common_candidate(n, common_mixin_classes, client_mixin_classes):
                common_scanned += 1
                if info["client_class_refs"]:
                    common_hazards.append({
                        "entry": n,
                        "client_class_refs": info["client_class_refs"],
                        "client_descriptor_refs": info["client_descriptor_refs"][:10],
                        "has_only_in_annotation": info["has_only_in_annotation"],
                    })

        if bad_versions:
            issues.append(f"Classfiles newer than Java 17 (major > 61): {len(bad_versions)} (sample: {bad_versions[:5]})")
        if parse_errors:
            issues.append(f"Classfile parse errors: {parse_errors[:5]}")
        if common_hazards:
            warnings.append(f"Bytecode scan found {len(common_hazards)} common-package classes referencing client classes")

        branding = {
            "compilium-logo.jpg": "compilium-logo.jpg" in name_set,
            "assets/compilium/textures/gui/logo.png": "assets/compilium/textures/gui/logo.png" in name_set,
        }

    return {
        "jar_path": str(jar_path),
        "size_bytes": len(raw_bytes),
        "sha256": sha256,
        "expected_version": expected_version,
        "total_entries": len(names),
        "total_classfiles": all_class_count,
        "major_version_distribution": {str(k): v for k, v in sorted(major_versions.items())},
        "java17_compliant": len(bad_versions) == 0,
        "exact_duplicates": exact_dups,
        "case_insensitive_duplicates": ci_dups,
        "nested_jars": nested_jars,
        "unexpected_nested_jars": unexpected_jars,
        "unintended_entries": unintended,
        "mods_toml": mods_toml_info,
        "manifest": manifest_info,
        "licenses": {
            "missing_root": missing_licenses,
            "license_entries": license_dir_files,
        },
        "guava_bridge": {
            "googleaccess_class_manual": googleaccess_manual,
            "googleaccess_raw_class": googleaccess_raw,
            "googleimpl_named_classes": googleimpl_classes,
            "ferrite_malte0811_classes": ferrite_impl_classes,
        },
        "branding": branding,
        "bytecode_common_scan": {
            "classes_scanned": common_scanned,
            "hazard_count": len(common_hazards),
            "hazards": common_hazards,
        },
        "issues": issues,
        "warnings": warnings,
        "passed": len(issues) == 0,
    }


def print_summary(report: dict[str, Any]) -> None:
    print(f"JAR: {report['jar_path']}")
    print(f"Size: {report['size_bytes']} bytes | SHA-256: {report['sha256']}")
    print(f"Entries: {report['total_entries']} | Classfiles: {report['total_classfiles']} | Major versions: {report['major_version_distribution']}")
    print(f"Expected version: {report['expected_version']} | Java 17 compliant: {report['java17_compliant']}")
    mf = report["manifest"]
    print(f"Manifest Implementation-Version: {mf.get('Implementation-Version')} | MixinConfigs: {mf.get('MixinConfigs')}")
    for c in mf.get("configs", []):
        print(f"  - {c['config']}: present={c.get('present')}, refmap_exists={c.get('refmap_exists')}, "
              f"declared={c.get('declared_count', 0)}, mapped={c.get('refmap_mapped_count', 0)}, "
              f"dynamic={c.get('dynamic_class_count', 0)}, missing={len(c.get('missing_classes', []))}")
    gb = report["guava_bridge"]
    print(f"Guava bridge: class_manual={len(gb['googleaccess_class_manual'])}, raw_class={len(gb['googleaccess_raw_class'])}, "
          f"googleimpl_named={len(gb['googleimpl_named_classes'])}, malte0811={len(gb['ferrite_malte0811_classes'])}")
    print(f"Licenses: missing_root={report['licenses']['missing_root']}, entries={len(report['licenses']['license_entries'])}")
    for le in report["licenses"]["license_entries"]:
        print(f"  - {le}")
    bc = report["bytecode_common_scan"]
    print(f"Bytecode common-package scan: {bc['classes_scanned']} classes scanned, {bc['hazard_count']} with client class refs")
    for h in bc["hazards"]:
        print(f"  ! {h['entry']} (OnlyIn={h['has_only_in_annotation']}): {h['client_class_refs'][:6]}")
    print(f"Issues ({len(report['issues'])}):")
    for iss in report["issues"]:
        print(f"  [FAIL] {iss}")
    print(f"Warnings ({len(report['warnings'])}):")
    for w in report["warnings"]:
        print(f"  [WARN] {w}")
    print(f"RESULT: {'PASS' if report['passed'] else 'FAIL'}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path, help="Path to JAR file to inspect")
    parser.add_argument("--expected-version", default="1.1.0-dev.3", help="Expected version string")
    parser.add_argument("--json", type=Path, help="Optional JSON report output path")
    args = parser.parse_args()

    try:
        report = verify_jar(args.jar.resolve(), expected_version=args.expected_version)
    except (OSError, BadZipFile, ValueError) as exc:
        print(f"[FATAL] {exc}")
        return 2

    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print_summary(report)
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
