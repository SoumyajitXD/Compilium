"""Run balanced, serial A/B benchmark trials and report paired uncertainty.

This runner intentionally never selects or drops a result because it looks
good. It only rejects a result when the in-game motion guard reports that the
fixed camera contract was broken or when the environment fingerprint differs.
"""
import glob
import json
import math
import os
import random
import subprocess
import sys
import time

JAVA_HOME = os.environ.get("JAVA_HOME", "")
GRADLEW = r".\gradlew.bat"
RESULTS_DIR = r"run-benchmark-singleplayer\compilium-benchmarks\results"
# These two userdev tasks both load Compilium source. They are suitable only
# for candidate-on/off development experiments, never the release control.
INACTIVE_CANDIDATE = "runClientBenchmarkSingleplayerBaseline"
ACTIVE_CANDIDATE = "runClientBenchmarkSingleplayerOptimized"


def get_latest_result(after_timestamp):
    candidates = [(os.path.getmtime(path), path) for path in glob.glob(os.path.join(RESULTS_DIR, "*.json"))
                  if os.path.getmtime(path) >= after_timestamp - 1]
    return max(candidates)[1] if candidates else None


def run_trial(label, task_name):
    env = os.environ.copy()
    env["JAVA_HOME"] = JAVA_HOME
    env["PATH"] = os.path.join(JAVA_HOME, "bin") + os.pathsep + env.get("PATH", "")
    start = time.time()
    print(f"Starting {label}: {task_name}")
    completed = subprocess.run([GRADLEW, task_name], env=env, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True)
    if completed.returncode:
        raise RuntimeError(f"{label} failed ({completed.returncode}):\n{completed.stdout[-1500:]}")
    path = get_latest_result(start)
    if not path:
        raise RuntimeError(f"{label} wrote no JSON result")
    with open(path, encoding="utf-8") as stream:
        data = json.load(stream)
    if not data.get("validTrial", False):
        raise RuntimeError(f"{label} invalidated by movement: {data.get('maxCameraPositionDrift')} blocks, "
                           f"{data.get('maxCameraRotationDrift')} degrees")
    print(f"Finished {label}: median={data['medianFrameMs']:.4f}ms p95={data['p95FrameMs']:.4f}ms")
    return {"label": label, "file": os.path.basename(path), "data": data}


def balanced_sequence(pair_count, seed):
    """Each pair contains A and B once; order is random but deterministic and balanced."""
    rng = random.Random(seed)
    orders = ["AB", "BA"] * ((pair_count + 1) // 2)
    rng.shuffle(orders)
    orders = orders[:pair_count]
    return [(f"P{index + 1}{state}", INACTIVE_CANDIDATE if state == "A" else ACTIVE_CANDIDATE)
            for index, order in enumerate(orders) for state in order]


def fingerprint(data):
    keys = ("dimension", "javaVersion", "forgeVersion", "embeddiumLoaded", "installedModsSha256", "resolution",
            "renderDistanceChunks", "simulationDistanceChunks", "graphicsMode", "fov", "warmupTicks", "measurementTicks",
            "scenario", "expectedWorldFolder")
    return tuple((key, data.get(key)) for key in keys)


def percentile(values, p):
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, max(0, math.ceil(len(ordered) * p) - 1))]


def bootstrap_ci(deltas, seed, rounds=10000):
    """Deterministic percentile bootstrap CI for the mean paired frame-time delta."""
    rng = random.Random(seed)
    means = [sum(rng.choice(deltas) for _ in deltas) / len(deltas) for _ in range(rounds)]
    return percentile(means, 0.025), percentile(means, 0.975)


def analyze(results, seed):
    reference = fingerprint(results[0]["data"])
    for result in results:
        if fingerprint(result["data"]) != reference:
            raise RuntimeError(f"environment fingerprint mismatch in {result['label']}")
    pairs = []
    for index in range(0, len(results), 2):
        first, second = results[index], results[index + 1]
        baseline = first if first["label"].endswith("A") else second
        optimized = first if first["label"].endswith("B") else second
        pairs.append((baseline, optimized))
    deltas = [optimized["data"]["medianFrameMs"] - baseline["data"]["medianFrameMs"] for baseline, optimized in pairs]
    mean_delta = sum(deltas) / len(deltas)
    baseline_mean = sum(pair[0]["data"]["medianFrameMs"] for pair in pairs) / len(pairs)
    ci_low, ci_high = bootstrap_ci(deltas, seed)
    report = {
        "protocol": "balanced randomized paired A/B; no outcome-based exclusions",
        "seed": seed,
        "rawTrials": results,
        "medianFrameMsPairedDelta": deltas,
        "meanPairedDeltaMs": mean_delta,
        "meanPairedDeltaPercent": mean_delta / baseline_mean * 100.0,
        "bootstrap95CiMs": [ci_low, ci_high],
        "interpretation": "neutral" if ci_low <= 0.0 <= ci_high else "directional; repeat before claiming release benefit"
    }
    print(json.dumps(report, indent=2))
    output = f"benchmark_summary_{int(time.time())}.json"
    with open(output, "w", encoding="utf-8") as stream:
        json.dump(report, stream, indent=2)
    print(f"Saved {output}")


if __name__ == "__main__":
    scenario = sys.argv[1] if len(sys.argv) > 1 else "normal"
    pairs = int(sys.argv[2]) if len(sys.argv) > 2 else 6
    seed = int(sys.argv[3]) if len(sys.argv) > 3 else 1001000
    if pairs < 6:
        raise SystemExit("Use at least six pairs (six valid trials per state); shorter suites are discovery only.")
    subprocess.run([sys.executable, "scripts/prepare_scenarios.py", scenario], check=True)
    results = []
    for label, task in balanced_sequence(pairs, seed):
        results.append(run_trial(label, task))
        time.sleep(3)
    analyze(results, seed)
