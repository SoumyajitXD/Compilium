"""Complete static Mixin Conflict Matrix & Side-Boundary Audit across all Compilium mixin configs.

Parses all 5 mixin JSONs in genesis-renderer (including dynamic discovery for
embeddium.mixins.json matching SodiumMixinPlugin), extracts Java @Mixin targets,
priorities, injectors, overwrites, redirects, accessors/invokers, and flags
cross-config collisions, semantic risks, and client/common side-boundary imports.

Usage:
    python scripts/mixin_conflict_matrix.py [--root <source_root>] [--json <out.json>] [--markdown <out.md>]
"""
from __future__ import annotations

import argparse
from collections import defaultdict
import json
from pathlib import Path
import re
from typing import Any

MIXIN_CONFIGS = [
    "embeddium.mixins.json",
    "compilium.mixins.json",
    "compilium.ferritecore.mixins.json",
    "compilium.immediatelyfast.mixins.json",
    "compilium.modernfix.mixins.json",
]

INJECTOR_NAMES = [
    "Inject",
    "Redirect",
    "Overwrite",
    "ModifyVariable",
    "ModifyArg",
    "ModifyArgs",
    "ModifyConstant",
    "ModifyExpressionValue",
    "WrapOperation",
    "Accessor",
    "Invoker",
]

CLIENT_IMPORT_PREFIXES = (
    "net.minecraft.client.",
    "net.minecraftforge.client.",
    "com.mojang.blaze3d.",
    "org.lwjgl.",
    "me.jellysquid.mods.sodium.client.",
    "com.soumyajit.compilium.client.",
)

# High-risk classes/subsystems for semantic, cache, threading, resource-reload, or Oculus conflicts.
RISK_PATTERNS: dict[str, tuple[str, str]] = {
    "Oculus/Shader": (
        r"(LevelRenderer|EntityRenderDispatcher|BlockEntityRenderDispatcher|GameRenderer|"
        r"ChunkRender|RenderType|ShaderInstance|LightTexture|FogRenderer|DimensionSpecialEffects|"
        r"GlStateManager|BufferUploader|BufferBuilder|VertexBuffer|WorldRenderer|SodiumWorldRenderer)",
        "Touches rendering pipeline / shader hooks commonly wrapped or redirected by Oculus/Iris.",
    ),
    "Font/Text": (
        r"(Font$|FontManager|FontSet|StringSplitter|BakedGlyph|GlyphProvider|FontTexture)",
        "Shared text rendering/layout path; cache coherency & resource-reload sensitive.",
    ),
    "Model/Baking": (
        r"(SimpleBakedModel|MultiPart|MultiVariant|Selector|BlockModel|BakedQuad|"
        r"ModelResourceLocation|ModelDataManager|SimpleModelBuilder|CubeDefinition|Transformation)",
        "Model baking/deduplication path; interacts with resource reload, thread safety, and EMF/CTM.",
    ),
    "BlockState/Cache": (
        r"(BlockStateBase|StateHolder|WallBlock|BooleanProperty|Property$|PalettedContainer)",
        "Core block/state memory layout & cache; mutations can affect chunk loading and thread safety.",
    ),
    "Registry/Concurrency": (
        r"(MappedRegistry|NamespacedWrapper|ForgeRegistry|NamespacedHolderHelper|"
        r"RegistryObject|RegistryOps|TagEntry|TagOrElementLocation|MinecraftServer)",
        "Registry/tag/server hot path; CME, initialization order, and dedicated-server sensitive.",
    ),
    "Entity/Particle": (
        r"(EntityRenderer|ParticleEngine|ClientLevel|TextureAtlas|SkinManager|Frustum)",
        "World/entity/particle loop; overlaps with EntityCulling, EMF, and frame-time budgets.",
    ),
}

IMPORT_RE = re.compile(r"^\s*import\s+(?:static\s+)?([A-Za-z0-9_.*]+)\s*;", re.MULTILINE)
PACKAGE_RE = re.compile(r"^\s*package\s+([A-Za-z0-9_.]+)\s*;", re.MULTILINE)
CLASS_DECL_RE = re.compile(r"\b(?:class|interface|enum|record)\s+([A-Za-z0-9_$]+)")
METHOD_NAME_BEFORE_BODY_RE = re.compile(
    r"(?:public|protected|private|static|final|abstract|synchronized|native|default|\s|<[^>]*>|\[|\]|[A-Za-z0-9_.$?])+"
    r"\s+([A-Za-z0-9_$]+)\s*\("
)


def strip_comments_keep_strings(src: str) -> str:
    """Remove // and /* */ comments while preserving string/char literals."""
    out: list[str] = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if c == "/" and nxt == "/":
            while i < n and src[i] != "\n":
                i += 1
        elif c == "/" and nxt == "*":
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                if src[i] == "\n":
                    out.append("\n")
                i += 1
            i += 2
        elif c in ('"', "'"):
            quote = c
            out.append(c)
            i += 1
            while i < n:
                ch = src[i]
                out.append(ch)
                if ch == "\\" and i + 1 < n:
                    out.append(src[i + 1])
                    i += 2
                    continue
                i += 1
                if ch == quote:
                    break
        else:
            out.append(c)
            i += 1
    return "".join(out)


def extract_balanced_parens(text: str, open_idx: int) -> tuple[str, int]:
    """Return content inside (...) starting at open_idx and index right after closing ')'."""
    depth = 0
    i = open_idx
    n = len(text)
    in_str: str | None = None
    while i < n:
        ch = text[i]
        if in_str:
            if ch == "\\" and i + 1 < n:
                i += 2
                continue
            if ch == in_str:
                in_str = None
        else:
            if ch in ('"', "'"):
                in_str = ch
            elif ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    return text[open_idx + 1 : i], i + 1
        i += 1
    return text[open_idx + 1 :], n


def split_top_level(args: str, sep: str = ",") -> list[str]:
    """Split args by sep at top-level (ignoring nested (), {}, [] and strings)."""
    parts: list[str] = []
    buf: list[str] = []
    depth = 0
    in_str: str | None = None
    i = 0
    while i < len(args):
        ch = args[i]
        if in_str:
            buf.append(ch)
            if ch == "\\" and i + 1 < len(args):
                buf.append(args[i + 1])
                i += 2
                continue
            if ch == in_str:
                in_str = None
        else:
            if ch in ('"', "'"):
                in_str = ch
                buf.append(ch)
            elif ch in "({[":
                depth += 1
                buf.append(ch)
            elif ch in ")}]":
                depth -= 1
                buf.append(ch)
            elif ch == sep and depth == 0:
                part = "".join(buf).strip()
                if part:
                    parts.append(part)
                buf = []
                i += 1
                continue
            else:
                buf.append(ch)
        i += 1
    tail = "".join(buf).strip()
    if tail:
        parts.append(tail)
    return parts


def parse_string_list(expr: str) -> list[str]:
    return re.findall(r'"([^"]*)"', expr)


def parse_class_list(expr: str) -> list[str]:
    return [m.strip() for m in re.findall(r"([A-Za-z0-9_.$]+)\.class\b", expr)]


def parse_kv_args(arg_str: str) -> dict[str, str]:
    kv: dict[str, str] = {}
    if not arg_str.strip():
        return kv
    parts = split_top_level(arg_str)
    for idx, part in enumerate(parts):
        m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.+)$", part, re.DOTALL)
        if m:
            kv[m.group(1)] = m.group(2).strip()
        elif idx == 0:
            kv["value"] = part.strip()
    return kv


def find_annotations(code: str, names: list[str]) -> list[dict[str, Any]]:
    pattern = re.compile(r"@(" + "|".join(re.escape(n) for n in names) + r")\b")
    results: list[dict[str, Any]] = []
    pos = 0
    while True:
        m = pattern.search(code, pos)
        if not m:
            break
        # Ensure not inside a string literal by checking preceding quote parity on same line.
        line_start = code.rfind("\n", 0, m.start()) + 1
        prefix = code[line_start : m.start()]
        if prefix.count('"') % 2 == 1:
            pos = m.end()
            continue
        name = m.group(1)
        end = m.end()
        # Skip whitespace
        ws_end = end
        while ws_end < len(code) and code[ws_end].isspace():
            ws_end += 1
        arg_str = ""
        after = end
        if ws_end < len(code) and code[ws_end] == "(":
            arg_str, after = extract_balanced_parens(code, ws_end)
        results.append({"name": name, "args": arg_str, "start": m.start(), "end": after})
        pos = after
    return results


def parse_at_points(at_expr: str) -> list[dict[str, Any]]:
    points: list[dict[str, Any]] = []
    for m in re.finditer(r"@At\s*\(", at_expr):
        open_idx = at_expr.find("(", m.start())
        inner, _ = extract_balanced_parens(at_expr, open_idx)
        kv = parse_kv_args(inner)
        val = parse_string_list(kv.get("value", ""))
        tgt = parse_string_list(kv.get("target", ""))
        shift = kv.get("shift")
        ordinal = kv.get("ordinal")
        points.append({
            "value": val[0] if val else kv.get("value", ""),
            "target": tgt[0] if tgt else None,
            "shift": shift,
            "ordinal": int(ordinal) if ordinal and ordinal.strip().isdigit() else ordinal,
        })
    return points


def normalize_method_name(raw: str) -> str:
    """Extract bare method name from descriptors like 'foo(I)V' or 'foo*' or 'foo'."""
    s = raw.strip()
    if "(" in s:
        s = s.split("(", 1)[0]
    if ";" in s and not s.startswith("L"):
        s = s.split(";", 1)[-1]
    return s.strip()


def resolve_class_name(raw: str, pkg: str, imports: list[str]) -> str:
    """Resolve a simple or nested class name to FQN using imports and package."""
    clean = raw.strip().replace("/", ".")
    if clean.startswith("L") and clean.endswith(";"):
        clean = clean[1:-1]
    # Explicit FQN already (contains a lowercase package segment)
    if re.search(r"^[a-z][a-z0-9_]*\.", clean):
        return clean
    parts = clean.split(".")
    head = parts[0]
    tail = ".".join(parts[1:])
    for imp in imports:
        if imp.endswith("." + head):
            return f"{imp}.{tail}" if tail else imp
    # Fallback common java.lang
    if head in ("String", "Object", "Integer", "Long", "Double", "Float", "Boolean"):
        return f"java.lang.{clean}"
    return f"{pkg}.{clean}" if pkg else clean


def find_enclosing_method(code: str, after_idx: int) -> str | None:
    """Find the method name declared right after an annotation (skipping sibling annotations)."""
    snippet = code[after_idx : after_idx + 800]
    # Strip leading annotations and whitespace
    idx = 0
    while idx < len(snippet):
        while idx < len(snippet) and snippet[idx].isspace():
            idx += 1
        if idx < len(snippet) and snippet[idx] == "@":
            m_ann = re.match(r"@[A-Za-z0-9_.$]+", snippet[idx:])
            if not m_ann:
                break
            idx += m_ann.end()
            while idx < len(snippet) and snippet[idx].isspace():
                idx += 1
            if idx < len(snippet) and snippet[idx] == "(":
                _, idx = extract_balanced_parens(snippet, idx)
            continue
        break
    rest = snippet[idx:]
    # Stop at { or ;
    stop = len(rest)
    for delim in ("{", ";"):
        pos = rest.find(delim)
        if 0 <= pos < stop:
            stop = pos
    header = rest[:stop]
    m = METHOD_NAME_BEFORE_BODY_RE.search(header)
    return m.group(1) if m else None


def find_java_source(source_roots: list[Path], fqcn: str) -> Path | None:
    rel = Path(*fqcn.split(".")).with_suffix(".java")
    for root in source_roots:
        cand = root / rel
        if cand.is_file():
            return cand
    return None


def discover_embeddium_mixins(source_roots: list[Path]) -> list[tuple[str, Path]]:
    """Mirror SodiumMixinPlugin.getMixins():
    SodiumMixinPlugin checks core/modcompat existence, then takes .getParent()
    (me/jellysquid/mods/sodium/mixin/) and recursively scans all subpackages
    (core, features, modcompat, workarounds).
    """
    found: list[tuple[str, Path]] = []
    seen: set[str] = set()
    base_pkg = Path("me/jellysquid/mods/sodium/mixin")
    for root in source_roots:
        mixin_root = root / base_pkg
        if not mixin_root.is_dir():
            continue
        if not ((mixin_root / "core").is_dir() or (mixin_root / "modcompat").is_dir()):
            continue
        for java_file in sorted(mixin_root.rglob("*.java")):
            text = java_file.read_text(encoding="utf-8", errors="replace")
            clean = strip_comments_keep_strings(text)
            if not re.search(r"@Mixin\b", clean):
                continue
            rel = java_file.relative_to(mixin_root).with_suffix("")
            short_name = ".".join(rel.parts)
            if short_name not in seen:
                seen.add(short_name)
                found.append((short_name, java_file))
    return found


def parse_mixin_file(config_name: str, side: str, short_name: str, java_path: Path) -> dict[str, Any]:
    raw = java_path.read_text(encoding="utf-8", errors="replace")
    code = strip_comments_keep_strings(raw)

    pkg_m = PACKAGE_RE.search(code)
    pkg = pkg_m.group(1) if pkg_m else ""
    imports = IMPORT_RE.findall(code)
    client_imports = sorted({
        imp for imp in imports if any(imp.startswith(prefix) for prefix in CLIENT_IMPORT_PREFIXES)
    })
    # Also scan body for FQN client refs without import
    fqn_client_refs = sorted({
        m.group(0)
        for m in re.finditer(
            r"\b(?:net\.minecraft\.client|net\.minecraftforge\.client|com\.mojang\.blaze3d|"
            r"org\.lwjgl|me\.jellysquid\.mods\.sodium\.client|com\.soumyajit\.compilium\.client)\.[A-Za-z0-9_.$]+",
            code,
        )
    })

    mixin_anns = find_annotations(code, ["Mixin"])
    targets: list[str] = []
    priority = 1000
    remap_mixin = True
    for ann in mixin_anns:
        kv = parse_kv_args(ann["args"])
        if "value" in kv:
            for cls in parse_class_list(kv["value"]):
                targets.append(resolve_class_name(cls, pkg, imports))
        if "targets" in kv:
            for t in parse_string_list(kv["targets"]):
                targets.append(t.replace("/", "."))
        if "priority" in kv:
            pm = re.search(r"-?\d+", kv["priority"])
            if pm:
                priority = int(pm.group(0))
        if "remap" in kv and "false" in kv["remap"].lower():
            remap_mixin = False
    # Deduplicate preserving order
    targets = list(dict.fromkeys(targets))

    injectors: list[dict[str, Any]] = []
    for ann in find_annotations(code, INJECTOR_NAMES):
        kind = ann["name"]
        kv = parse_kv_args(ann["args"])
        methods: list[str] = []
        if "method" in kv:
            methods = parse_string_list(kv["method"])
        elif kind in ("Accessor", "Invoker") and "value" in kv:
            methods = parse_string_list(kv["value"])
        handler = find_enclosing_method(code, ann["end"])
        if kind == "Overwrite" and handler and not methods:
            methods = [handler]
        if kind in ("Accessor", "Invoker") and not methods and handler:
            methods = [f"(inferred:{handler})"]
        at_points = parse_at_points(kv["at"]) if "at" in kv else []
        remap = None
        if "remap" in kv:
            remap = "false" not in kv["remap"].lower()
        require = None
        if "require" in kv:
            rm = re.search(r"-?\d+", kv["require"])
            require = int(rm.group(0)) if rm else kv["require"]
        injectors.append({
            "kind": kind,
            "handler": handler,
            "methods": methods,
            "normalized_methods": [normalize_method_name(m) for m in methods],
            "at": at_points,
            "remap": remap,
            "require": require,
            "cancellable": "true" in kv.get("cancellable", "").lower(),
        })

    # Detect dynamic / pseudo-mixin or mixin interface
    cls_m = CLASS_DECL_RE.search(code)
    fqcn = f"{pkg}.{short_name}" if pkg else short_name

    # Risk tags
    risks: list[dict[str, str]] = []
    for tgt in targets:
        simple = tgt.rsplit(".", 1)[-1]
        for category, (pat, desc) in RISK_PATTERNS.items():
            if re.search(pat, simple):
                risks.append({"category": category, "target": tgt, "note": desc})

    side_hazard = side in ("common", "server") and bool(client_imports or fqn_client_refs)

    return {
        "config": config_name,
        "side": side,
        "short_name": short_name,
        "fqcn": fqcn,
        "class_name": cls_m.group(1) if cls_m else short_name,
        "file": str(java_path),
        "targets": targets,
        "priority": priority,
        "remap": remap_mixin,
        "injectors": injectors,
        "client_imports": client_imports,
        "fqn_client_refs": fqn_client_refs,
        "side_hazard": side_hazard,
        "risks": risks,
    }


def analyze_workspace(source_root: Path) -> dict[str, Any]:
    gr = source_root / "genesis-renderer"
    resources = gr / "src" / "main" / "resources"
    source_roots = [
        gr / "src" / "main" / "java",
        gr / "src" / "compilium" / "java",
        gr / "src" / "compat" / "java",
        gr / "src" / "legacy" / "java",
    ]
    source_roots = [r for r in source_roots if r.is_dir()]

    all_mixins: list[dict[str, Any]] = []
    missing_sources: list[dict[str, str]] = []
    config_summaries: list[dict[str, Any]] = []

    for cfg_name in MIXIN_CONFIGS:
        cfg_path = resources / cfg_name
        if not cfg_path.is_file():
            config_summaries.append({"config": cfg_name, "error": "missing"})
            continue
        cfg = json.loads(cfg_path.read_text(encoding="utf-8"))
        pkg = cfg["package"]
        entries: list[tuple[str, str, Path | None]] = []
        for side_key, side_label in (("mixins", "common"), ("client", "client"), ("server", "server")):
            for short_name in cfg.get(side_key, []):
                fqcn = f"{pkg}.{short_name}"
                entries.append((side_label, short_name, find_java_source(source_roots, fqcn)))

        dynamic = False
        if cfg_name == "embeddium.mixins.json" and not entries:
            dynamic = True
            for short_name, java_path in discover_embeddium_mixins(source_roots):
                entries.append(("client", short_name, java_path))

        counts = defaultdict(int)
        for side_label, short_name, java_path in entries:
            counts[side_label] += 1
            if java_path is None:
                missing_sources.append({"config": cfg_name, "side": side_label, "short_name": short_name})
                continue
            all_mixins.append(parse_mixin_file(cfg_name, side_label, short_name, java_path))

        config_summaries.append({
            "config": cfg_name,
            "package": pkg,
            "plugin": cfg.get("plugin"),
            "refmap": cfg.get("refmap"),
            "minVersion": cfg.get("minVersion"),
            "required": cfg.get("required"),
            "dynamic_discovery": dynamic,
            "counts": dict(counts),
            "total": len(entries),
        })

    # Target collisions (2+ mixins targeting same class)
    by_target: dict[str, list[dict[str, Any]]] = defaultdict(list)
    for m in all_mixins:
        for t in m["targets"]:
            by_target[t].append(m)

    collisions: list[dict[str, Any]] = []
    for target, mixins in sorted(by_target.items()):
        if len(mixins) < 2:
            continue
        configs_involved = sorted({m["config"] for m in mixins})
        # Map normalized method names -> list of (mixin, kind)
        method_hits: dict[str, list[dict[str, Any]]] = defaultdict(list)
        for m in mixins:
            for inj in m["injectors"]:
                if inj["kind"] in ("Accessor", "Invoker"):
                    continue
                for nm in inj["normalized_methods"]:
                    if nm and nm != "<init>":
                        method_hits[nm].append({
                            "config": m["config"],
                            "mixin": m["short_name"],
                            "kind": inj["kind"],
                            "priority": m["priority"],
                            "at": [a["value"] for a in inj["at"]],
                        })
                    elif nm == "<init>":
                        method_hits["<init>"].append({
                            "config": m["config"],
                            "mixin": m["short_name"],
                            "kind": inj["kind"],
                            "priority": m["priority"],
                            "at": [a["value"] for a in inj["at"]],
                        })
        method_overlaps = {
            method: hits for method, hits in sorted(method_hits.items())
            if len({(h["config"], h["mixin"]) for h in hits}) >= 2
        }
        has_high_risk_inj = any(
            inj["kind"] in ("Overwrite", "Redirect", "WrapOperation")
            for m in mixins for inj in m["injectors"]
        )
        priorities = sorted({m["priority"] for m in mixins})
        collisions.append({
            "target": target,
            "mixin_count": len(mixins),
            "cross_config": len(configs_involved) > 1,
            "configs": configs_involved,
            "priorities": priorities,
            "has_overwrite_or_redirect": has_high_risk_inj,
            "method_overlaps": method_overlaps,
            "mixins": [
                {
                    "config": m["config"],
                    "side": m["side"],
                    "short_name": m["short_name"],
                    "priority": m["priority"],
                    "injector_kinds": sorted({i["kind"] for i in m["injectors"]}),
                }
                for m in mixins
            ],
        })

    overwrites = []
    redirects = []
    non_default_priorities = []
    side_hazards = []
    risk_hits = []
    injector_totals: dict[str, int] = defaultdict(int)

    for m in all_mixins:
        if m["priority"] != 1000:
            non_default_priorities.append({
                "config": m["config"],
                "mixin": m["short_name"],
                "targets": m["targets"],
                "priority": m["priority"],
            })
        if m["side_hazard"]:
            side_hazards.append({
                "config": m["config"],
                "side": m["side"],
                "mixin": m["short_name"],
                "targets": m["targets"],
                "client_imports": m["client_imports"],
                "fqn_client_refs": m["fqn_client_refs"],
            })
        for r in m["risks"]:
            risk_hits.append({
                "config": m["config"],
                "mixin": m["short_name"],
                "side": m["side"],
                **r,
            })
        for inj in m["injectors"]:
            injector_totals[inj["kind"]] += 1
            entry = {
                "config": m["config"],
                "side": m["side"],
                "mixin": m["short_name"],
                "targets": m["targets"],
                "priority": m["priority"],
                "handler": inj["handler"],
                "methods": inj["methods"],
                "at": inj["at"],
            }
            if inj["kind"] == "Overwrite":
                overwrites.append(entry)
            elif inj["kind"] in ("Redirect", "WrapOperation"):
                redirects.append({**entry, "kind": inj["kind"]})

    # Also check for @Mixin files in embeddium's root directly under mixin/ (outside subpackages)
    extra_unregistered_embeddium: list[str] = []
    for root in source_roots:
        emb_dir = root / "me/jellysquid/mods/sodium/mixin"
        if not emb_dir.is_dir():
            continue
        for jf in sorted(emb_dir.glob("*.java")):
            if re.search(r"@Mixin\b", strip_comments_keep_strings(jf.read_text(encoding="utf-8", errors="replace"))):
                extra_unregistered_embeddium.append(str(jf.name))

    return {
        "source_root": str(source_root),
        "configs": config_summaries,
        "total_mixins_parsed": len(all_mixins),
        "missing_sources": missing_sources,
        "extra_unregistered_embeddium": extra_unregistered_embeddium,
        "injector_totals": dict(sorted(injector_totals.items())),
        "collisions": collisions,
        "cross_config_collisions": [c for c in collisions if c["cross_config"]],
        "method_overlap_collisions": [c for c in collisions if c["method_overlaps"]],
        "overwrites": overwrites,
        "redirects": redirects,
        "non_default_priorities": non_default_priorities,
        "side_hazards": side_hazards,
        "risk_hits": risk_hits,
    }


def render_markdown(report: dict[str, Any]) -> str:
    lines: list[str] = []
    lines.append("# Compilium Mixin Conflict Matrix")
    lines.append("")
    lines.append(f"- Source root: `{report['source_root']}`")
    lines.append(f"- Total mixins parsed: **{report['total_mixins_parsed']}**")
    lines.append(f"- Target collisions (2+ mixins): **{len(report['collisions'])}** ({len(report['cross_config_collisions'])} cross-config, {len(report['method_overlap_collisions'])} with same-method overlap)")
    lines.append(f"- `@Overwrite`: **{len(report['overwrites'])}** | `@Redirect`/`@WrapOperation`: **{len(report['redirects'])}**")
    lines.append(f"- Non-default priorities: **{len(report['non_default_priorities'])}** | Side hazards: **{len(report['side_hazards'])}**")
    lines.append("")

    lines.append("## 1. Config Inventory")
    lines.append("| Config | Dynamic | Common | Client | Server | Total | Plugin |")
    lines.append("|---|---|---:|---:|---:|---:|---|")
    for c in report["configs"]:
        counts = c.get("counts", {})
        lines.append(
            f"| `{c['config']}` | {'yes' if c.get('dynamic_discovery') else 'no'} | "
            f"{counts.get('common', 0)} | {counts.get('client', 0)} | {counts.get('server', 0)} | "
            f"{c.get('total', 0)} | `{c.get('plugin', '')}` |"
        )
    lines.append("")

    lines.append("## 2. Injector Totals")
    lines.append("| Annotation | Count |")
    lines.append("|---|---:|")
    for k, v in report["injector_totals"].items():
        lines.append(f"| `@{k}` | {v} |")
    lines.append("")

    lines.append("## 3. Target Collisions (2+ Mixins)")
    if not report["collisions"]:
        lines.append("No collisions found.")
    else:
        lines.append("| Target | Cross-Config | Priorities | Overwrite/Redirect | Method Overlaps | Mixins |")
        lines.append("|---|---|---|---|---|---|")
        for col in report["collisions"]:
            mix_str = ", ".join(f"`{m['config'].replace('.mixins.json','')}:{m['short_name']}`" for m in col["mixins"])
            mo_str = ", ".join(f"`{k}` ({len(v)})" for k, v in col["method_overlaps"].items()) or "—"
            lines.append(
                f"| `{col['target']}` | {'**YES**' if col['cross_config'] else 'no'} | "
                f"{col['priorities']} | {'**YES**' if col['has_overwrite_or_redirect'] else 'no'} | "
                f"{mo_str} | {mix_str} |"
            )
    lines.append("")

    lines.append("## 4. `@Overwrite` Inventory")
    if not report["overwrites"]:
        lines.append("None.")
    else:
        lines.append("| Config | Mixin | Targets | Methods | Priority |")
        lines.append("|---|---|---|---|---:|")
        for o in report["overwrites"]:
            lines.append(f"| `{o['config']}` | `{o['mixin']}` | `{', '.join(o['targets'])}` | `{', '.join(o['methods'])}` | {o['priority']} |")
    lines.append("")

    lines.append("## 5. `@Redirect` / `@WrapOperation` Inventory")
    if not report["redirects"]:
        lines.append("None.")
    else:
        lines.append("| Config | Mixin | Kind | Targets | Methods |")
        lines.append("|---|---|---|---|---|")
        for r in report["redirects"]:
            lines.append(f"| `{r['config']}` | `{r['mixin']}` | `@{r['kind']}` | `{', '.join(r['targets'])}` | `{', '.join(r['methods'])}` |")
    lines.append("")

    lines.append("## 6. Common/Server Side-Boundary Hazards")
    if not report["side_hazards"]:
        lines.append("No client imports detected in common/server mixins.")
    else:
        for h in report["side_hazards"]:
            lines.append(f"- `{h['config']}:{h['mixin']}` ({h['side']}) targets `{h['targets']}`: imports={h['client_imports']}, fqn={h['fqn_client_refs']}")
    lines.append("")

    lines.append("## 7. Non-Default Priorities")
    if not report["non_default_priorities"]:
        lines.append("All mixins use default priority 1000.")
    else:
        for p in report["non_default_priorities"]:
            lines.append(f"- `{p['config']}:{p['mixin']}` priority={p['priority']} targets=`{p['targets']}`")
    lines.append("")

    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parent.parent,
        help="Compilium source root (contains genesis-renderer/)",
    )
    parser.add_argument("--json", type=Path, help="Optional output path for structured JSON")
    parser.add_argument("--markdown", type=Path, help="Optional output path for Markdown table report")
    args = parser.parse_args()

    report = analyze_workspace(args.root.resolve())
    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(report, indent=2), encoding="utf-8")
    md = render_markdown(report)
    if args.markdown:
        args.markdown.parent.mkdir(parents=True, exist_ok=True)
        args.markdown.write_text(md, encoding="utf-8")
    else:
        print(md)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
