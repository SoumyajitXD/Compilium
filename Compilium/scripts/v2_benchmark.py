"""External CONTROL-A/CONTROL-B/TREATMENT benchmark provisioning and analysis.

This script intentionally refuses convenience substitutions: development source
classes are never accepted as treatment, controls cannot contain Compilium,
and every rejected capture remains recorded in the experiment manifest.
"""
from __future__ import annotations
import argparse, csv, gzip, hashlib, json, math, random, re, shutil, statistics, sys, time, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ROLES = ("control-a", "control-b", "treatment")
REQUIRED_RESULT = {"recorderModId", "recorderVersion", "phase", "frameCount", "frameEndTimestampsNanos", "medianFrameMs", "p90FrameMs", "p95FrameMs", "p99FrameMs", "worstFrameMs"}
VALID_MODES = ("stationary", "rotation", "traversal", "gui")
HIGHER_IS_BETTER_METRICS = {"averageFps", "onePercentLowFps", "pointOnePercentLowFps"}

def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""): digest.update(block)
    return digest.hexdigest()

def jar_has_compilium(path: Path) -> bool:
    try:
        with zipfile.ZipFile(path) as archive:
            names = archive.namelist()
            if any(name.lower().startswith("com/soumyajit/compilium/") for name in names):
                return True
            if "META-INF/mods.toml" in names:
                metadata = archive.read("META-INF/mods.toml").decode("utf-8", errors="replace")
                for section in re.split(r"(?m)^\s*\[\[", metadata)[1:]:
                    if re.match(r"mods\s*\]\]", section) and re.search(r"(?m)^\s*modId\s*=\s*[\"']compilium[\"']", section, re.IGNORECASE):
                        return True
            return False
    except zipfile.BadZipFile:
        return "compilium" in path.name.lower()

def copy_tree(source: Path, target: Path) -> None:
    if target.exists(): shutil.rmtree(target)
    shutil.copytree(source, target, ignore=shutil.ignore_patterns("logs", "crash-reports", "neutral-benchmark-results", "compilium-benchmarks"))

def inventory(instance: Path) -> list[dict]:
    mods = instance / "mods"
    return [{"name": item.name, "sha256": sha256(item)} for item in sorted(mods.glob("*.jar"))]

def _read_log_text(path: Path) -> str:
    if path.suffix == ".gz":
        with gzip.open(path, "rt", encoding="utf-8", errors="replace") as stream:
            return stream.read()
    return path.read_text(encoding="utf-8", errors="replace")

def contamination(instance: Path, role: str, expected_production_hash: str | None = None, require_log: bool = True) -> list[str]:
    findings: list[str] = []
    jars = list((instance / "mods").glob("*.jar"))
    compilium_jars = [jar for jar in jars if jar_has_compilium(jar)]
    logs_dir = instance / "logs"
    logs = sorted(list(logs_dir.glob("*.log")) + list(logs_dir.glob("*.log.gz"))) if logs_dir.is_dir() else []
    loaded_markers = ("loading mod: compilium", "mod file compilium", "com.soumyajit.compilium", "modid=compilium", "compilium client bootstrap", "compilium mixin plugin")
    log_hits = []
    for log in logs:
        try:
            text = _read_log_text(log).lower()
        except OSError:
            continue
        if any(marker in text for marker in loaded_markers): log_hits.append(log.name)
    if role.startswith("control"):
        if compilium_jars: findings.append("control-mods-contain-compilium:" + ",".join(j.name for j in compilium_jars))
        if log_hits: findings.append("control-loaded-compilium-evidence:" + ",".join(log_hits))
    else:
        if len(compilium_jars) != 1: findings.append("treatment-requires-exactly-one-production-compilium-jar")
        elif expected_production_hash and sha256(compilium_jars[0]) != expected_production_hash: findings.append("treatment-production-jar-hash-mismatch")
        if require_log and not log_hits: findings.append("treatment-missing-loaded-compilium-evidence")
    return findings

def provision(args: argparse.Namespace) -> None:
    base, world, output = Path(args.base).resolve(), Path(args.world).resolve(), Path(args.output).resolve()
    production, recorder = Path(args.production_jar).resolve(), Path(args.recorder_jar).resolve()
    world_name = getattr(args, "world_name", "NormalOverworldTraversal")
    forge_version = getattr(args, "forge_version", None)
    if not forge_version or not re.fullmatch(r"\d+\.\d+\.\d+", forge_version):
        raise ValueError("supply the actual Forge version with --forge-version")
    if any((output / role).exists() for role in ROLES):
        raise ValueError("output already contains a benchmark role; choose a new output directory")
    if any(output == source or output.is_relative_to(source) or source.is_relative_to(output)
           for source in (base, world)):
        raise ValueError("output must not overlap the base instance or world")
    if not (base / "mods").is_dir() or not world.is_dir(): raise ValueError("base must contain mods and world must be a directory")
    if not production.is_file() or not recorder.is_file(): raise ValueError("production and recorder JARs must exist")
    if jar_has_compilium(recorder): raise ValueError("neutral recorder artifact is contaminated by Compilium")
    production_hash, recorder_hash = sha256(production), sha256(recorder)
    recorder_source = ROOT / "neutral-benchmark-recorder" / "src"
    recorder_source_hash = tree_hash(recorder_source) if recorder_source.is_dir() else None
    for role in ROLES:
        instance = output / role
        copy_tree(base, instance)
        mods = instance / "mods"; mods.mkdir(exist_ok=True)
        for jar in list(mods.glob("*.jar")):
            if jar_has_compilium(jar): jar.unlink()
        shutil.copy2(recorder, mods / recorder.name)
        saves = instance / "saves"; saves.mkdir(exist_ok=True)
        copy_tree(world, saves / world_name)
        if role == "treatment": shutil.copy2(production, mods / production.name)
        metadata = {"role": role, "minecraft": "1.20.1", "forge": forge_version, "embeddium": "0.3.31",
                    "productionJarSha256": production_hash if role == "treatment" else None,
                    "neutralRecorderJarSha256": recorder_hash, "neutralRecorderSourceSha256": recorder_source_hash, "mods": inventory(instance),
                    "worldName": world_name, "worldSourceSha256": tree_hash(world), "createdUtc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
        (instance / "benchmark-metadata.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
        findings = contamination(instance, role, production_hash, require_log=False)
        if findings: raise RuntimeError(f"{role} rejected at provision: {findings}")

def tree_hash(directory: Path) -> str:
    digest = hashlib.sha256()
    for item in sorted(path for path in directory.rglob("*") if path.is_file()):
        digest.update(item.relative_to(directory).as_posix().encode()); digest.update(sha256(item).encode())
    return digest.hexdigest()

def balanced_order(pair_count: int, seed: int, left: str, right: str) -> list[str]:
    if pair_count < 1: raise ValueError("at least one pair")
    blocks = [left + "," + right, right + "," + left] * ((pair_count + 1) // 2)
    random.Random(seed).shuffle(blocks)
    return blocks[:pair_count]

def percentile(values: list[float], p: float) -> float:
    if not values: raise ValueError("empty percentile")
    ordered = sorted(values); return ordered[max(0, min(len(ordered)-1, math.ceil(len(ordered)*p)-1))]

def bootstrap_ci(deltas: list[float], seed: int, rounds: int = 10_000) -> tuple[float, float]:
    if len(deltas) < 2: raise ValueError("need two independent pairs")
    rng = random.Random(seed)
    samples = [statistics.fmean(rng.choice(deltas) for _ in deltas) for _ in range(rounds)]
    return percentile(samples, .025), percentile(samples, .975)

def validate_result(path: Path) -> dict:
    data = json.loads(path.read_text(encoding="utf-8")); missing = REQUIRED_RESULT - data.keys()
    if missing or data.get("recorderModId") != "neutralbenchmarkrecorder" or data.get("phase") != "COMPLETE":
        raise ValueError(f"malformed or non-measurement telemetry {path.name}: {sorted(missing)}")
    if data.get("sessionValid") is not True or data.get("invalidReason", "missing") is not None:
        raise ValueError(f"invalid or unqualified session {path.name}: {data.get('invalidReason', 'missing validity evidence')}")
    expected_samples = data.get("measurementTicks", 1200)
    if not isinstance(expected_samples, int) or isinstance(expected_samples, bool) or expected_samples < 1:
        raise ValueError(f"invalid measurementTicks in {path.name}")
    motion = data.get("motionEvidence")
    if not isinstance(motion, dict) or not isinstance(motion.get("samples"), int) or isinstance(motion.get("samples"), bool) or motion["samples"] != expected_samples:
        raise ValueError(f"missing or incomplete motion evidence {path.name}")
    for key in ("start", "end"):
        values = motion.get(key)
        if (not isinstance(values, list) or len(values) != 5 or any(
                not isinstance(v, (int, float)) or isinstance(v, bool) or not math.isfinite(v) for v in values)):
            raise ValueError(f"invalid motion {key} in {path.name}")
    for key in ("maxDisplacementBlocks", "maxYawDeltaDegrees", "maxPitchDeltaDegrees"):
        value = motion.get(key)
        if not isinstance(value, (int, float)) or isinstance(value, bool) or not math.isfinite(value) or value < 0:
            raise ValueError(f"invalid motion {key} in {path.name}")
    mode = data.get("mode")
    if mode not in VALID_MODES:
        raise ValueError(f"missing or invalid benchmark mode {path.name}")
    if mode in ("stationary", "gui") and (motion["maxDisplacementBlocks"] > .01 or
            motion["maxYawDeltaDegrees"] > .1 or motion["maxPitchDeltaDegrees"] > .1):
        raise ValueError(f"{mode} camera moved during {path.name}")
    if mode == "rotation" and motion["maxDisplacementBlocks"] > .01:
        raise ValueError(f"rotation camera translated during {path.name}")
    if mode == "traversal" and motion["maxDisplacementBlocks"] <= .5:
        raise ValueError(f"traversal run failed to move in {path.name}")
    timestamps = data["frameEndTimestampsNanos"]
    count = data["frameCount"]
    if (not isinstance(count, int) or isinstance(count, bool) or count < 600
            or not isinstance(timestamps, list) or len(timestamps) != count + 1
            or any(not isinstance(t, int) or isinstance(t, bool) for t in timestamps)):
        raise ValueError(f"insufficient or inconsistent frame evidence {path.name}")
    durations = [(end - start) / 1_000_000 for start, end in zip(timestamps, timestamps[1:])]
    if any(duration <= 0 for duration in durations):
        raise ValueError(f"non-monotonic frame timestamps {path.name}")
    expected = {"medianFrameMs": percentile(durations, .50), "p90FrameMs": percentile(durations, .90),
                "p95FrameMs": percentile(durations, .95), "p99FrameMs": percentile(durations, .99),
                "worstFrameMs": max(durations)}
    if count >= 1000 and "p999FrameMs" in data and data["p999FrameMs"] is not None:
        expected["p999FrameMs"] = percentile(durations, .999)
    for metric, value in expected.items():
        actual = data[metric]
        if (not isinstance(actual, (int, float)) or isinstance(actual, bool)
                or not math.isfinite(actual) or not math.isclose(actual, value, rel_tol=1e-9, abs_tol=1e-9)):
            raise ValueError(f"inconsistent {metric} in {path.name}")
    slow_1_count = max(1, math.ceil(len(durations) * .01))
    slowest_1 = sorted(durations, reverse=True)[:slow_1_count]
    slow_01_count = max(1, math.ceil(len(durations) * .001))
    slowest_01 = sorted(durations, reverse=True)[:slow_01_count]
    data["averageFps"] = 1000.0 * len(durations) / sum(durations)
    data["onePercentLowFps"] = 1000.0 * slow_1_count / sum(slowest_1)
    data["onePercentLowFrameCount"] = slow_1_count
    data["pointOnePercentLowFps"] = 1000.0 * slow_01_count / sum(slowest_01)
    data["pointOnePercentLowFrameCount"] = slow_01_count
    return data

def summarize_pairs(left: list[Path], right: list[Path], metric: str, seed: int) -> dict:
    if len(left) != len(right): raise ValueError("unpaired trial count")
    if len(left) < 2: raise ValueError("need at least two pairs for paired analysis")
    paths = left + right
    if len({sha256(path) for path in paths}) != len(paths):
        raise ValueError("duplicate capture supplied as an independent run")
    results = [validate_result(path) for path in paths]
    if len({result["mode"] for result in results}) != 1:
        raise ValueError("cannot compare different benchmark modes")
    if results and results[0]["mode"] in ("stationary", "rotation", "gui"):
        origin = results[0]["motionEvidence"]["start"]
        for result in results[1:]:
            start = result["motionEvidence"]["start"]
            yaw_delta = abs((start[3] - origin[3] + 180) % 360 - 180)
            if (math.dist(start[:3], origin[:3]) > .01 or yaw_delta > .1 or abs(start[4] - origin[4]) > .1):
                raise ValueError(f"{results[0]['mode']} captures have different camera positions or directions")
    a, b = [result[metric] for result in results[:len(left)]], [result[metric] for result in results[len(left):]]
    if any(v is None for v in a) or any(v is None for v in b):
        raise ValueError(f"metric {metric} unavailable in one or more captures")
    deltas = [right_value - left_value for left_value, right_value in zip(a, b)]
    ci = bootstrap_ci(deltas, seed)
    higher_better = metric in HIGHER_IS_BETTER_METRICS
    mean_a = statistics.fmean(a)
    rel_pct = (statistics.fmean(deltas) / mean_a * 100.0) if mean_a != 0 else 0.0
    if ci[0] <= 0.0 <= ci[1]:
        direction = "neutral_or_inconclusive"
    elif (ci[0] > 0.0 and higher_better) or (ci[1] < 0.0 and not higher_better):
        direction = "improved"
    else:
        direction = "regressed"
    return {"metric": metric, "higherIsBetter": higher_better, "sampleCountPerCondition": len(a),
            "leftMedian": statistics.median(a), "rightMedian": statistics.median(b),
            "pairedDeltaMedian": statistics.median(deltas), "pairedDeltaMean": statistics.fmean(deltas),
            "relativeDeltaPercent": rel_pct, "bootstrap95Ci": ci, "direction": direction,
            "runToRunStdevLeft": statistics.stdev(a), "runToRunStdevRight": statistics.stdev(b)}

def presentmon_summary(path: Path) -> dict:
    with path.open(newline="", encoding="utf-8-sig") as stream: rows = list(csv.DictReader(stream))
    if not rows: raise ValueError("empty PresentMon CSV")
    columns = list(rows[0].keys())
    normalized = {"".join(character.lower() for character in name if character.isalnum()): name for name in columns}
    metric_headers = {
        "CPU Frame Time": ("mscpuframetime", "msbetweenpresents", "frametime"),
        "CPU Busy": ("mscpubusy", "cpubusy"),
        "CPU Wait": ("mscpuwait", "cpuwait"),
        "GPU Time": ("msgputime", "gputime"),
        "GPU Busy": ("msgpubusy", "gpubusy"),
        "GPU Wait": ("msgpuwait", "gpuwait"),
        "Displayed Frame Time": ("displayedtime",),
        "Dropped Frames": ("droppedframes",),
        "Presentation Latency": ("displaylatency", "msrenderpresentlatency"),
    }
    available_metrics = {metric: [normalized[key] for key in keys if key in normalized]
                         for metric, keys in metric_headers.items()}
    available_fields = [name for name in columns if any(token in name.lower()
                        for token in ("cpu", "gpu", "present", "display", "dropped", "latency", "process", "swapchain", "frametime"))]
    numeric_stats = {}
    for metric, col_list in available_metrics.items():
        if not col_list:
            continue
        col = col_list[0]
        vals = []
        for row in rows:
            raw = row.get(col, "")
            if raw not in ("", "NA", "nan", "NaN"):
                try:
                    v = float(raw)
                    if math.isfinite(v) and v >= 0:
                        vals.append(v)
                except ValueError:
                    pass
        if vals:
            numeric_stats[metric] = {"median": statistics.median(vals), "mean": statistics.fmean(vals), "p95": percentile(vals, 0.95), "p99": percentile(vals, 0.99), "max": max(vals)}
    return {"rows": len(rows), "availableFields": available_fields,
            "availableMetrics": {metric: matches for metric, matches in available_metrics.items() if matches},
            "unavailableRequestedMetrics": [metric for metric, matches in available_metrics.items() if not matches],
            "summaryStats": numeric_stats}

def main() -> None:
    parser = argparse.ArgumentParser(); commands = parser.add_subparsers(required=True, dest="cmd")
    provision_parser = commands.add_parser("provision")
    for name in ("base", "world", "output", "production_jar", "recorder_jar"): provision_parser.add_argument("--" + name.replace("_", "-"), required=True)
    provision_parser.add_argument("--world-name", default="NormalOverworldTraversal")
    provision_parser.add_argument("--forge-version", required=True, help="actual Forge version installed in the base instance")
    order = commands.add_parser("order"); order.add_argument("--pairs", type=int, default=18); order.add_argument("--seed", type=int, default=1201201); order.add_argument("--left", default="control-a"); order.add_argument("--right", default="control-b")
    analyze = commands.add_parser("analyze"); analyze.add_argument("--left", nargs="+", required=True); analyze.add_argument("--right", nargs="+", required=True); analyze.add_argument("--metric", default="medianFrameMs"); analyze.add_argument("--seed", type=int, default=1201201)
    validate = commands.add_parser("validate"); validate.add_argument("result")
    pm = commands.add_parser("presentmon-summary"); pm.add_argument("csv")
    contam = commands.add_parser("check-contamination"); contam.add_argument("--instance", required=True); contam.add_argument("--role", required=True); contam.add_argument("--expected-hash"); contam.add_argument("--no-require-log", action="store_true")
    args = parser.parse_args()
    if args.cmd == "provision": provision(args)
    elif args.cmd == "order": print(json.dumps({"seed": args.seed, "blocks": balanced_order(args.pairs, args.seed, args.left, args.right)}, indent=2))
    elif args.cmd == "analyze": print(json.dumps(summarize_pairs(list(map(Path, args.left)), list(map(Path, args.right)), args.metric, args.seed), indent=2))
    elif args.cmd == "validate":
        result = validate_result(Path(args.result))
        print(json.dumps({key: result[key] for key in ("phase", "sessionValid", "mode", "frameCount", "motionEvidence", "averageFps", "onePercentLowFps", "pointOnePercentLowFps", "medianFrameMs", "p95FrameMs", "p99FrameMs", "worstFrameMs")}, indent=2))
    elif args.cmd == "presentmon-summary": print(json.dumps(presentmon_summary(Path(args.csv)), indent=2))
    else:
        findings = contamination(Path(args.instance), args.role, args.expected_hash, require_log=not args.no_require_log)
        print(json.dumps({"role": args.role, "clean": len(findings) == 0, "findings": findings}, indent=2))
        if findings: raise SystemExit(1)

if __name__ == "__main__": main()
