"""Automated offline production forgeclient benchmark & profiling runner.

Launches isolated role instances with fresh world restoration per trial, optional
PresentMon --v2_metrics capture by PID, and optional JFR capture for profiling runs.
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
_MC_DIR = Path(os.environ.get("COMPILIUM_MC_DIR", Path.home() / "AppData" / "Roaming" / ".minecraft"))
JAVA_EXE = Path(os.environ.get("COMPILIUM_JAVA17_EXE", str(Path(os.environ["JAVA_HOME"]) / "bin" / "java.exe") if os.environ.get("JAVA_HOME") else "java"))
PRESENTMON_EXE = Path(os.environ.get("COMPILIUM_PRESENTMON_EXE", "PresentMon.exe"))
MC_VANILLA_JSON = Path(os.environ.get("COMPILIUM_MC_JSON", str(_MC_DIR / "versions" / "Forge1.20.1" / "Forge1.20.1.json")))
MC_LIBRARIES = Path(os.environ.get("COMPILIUM_MC_LIBRARIES", str(_MC_DIR / "libraries")))
MC_ASSETS = Path(os.environ.get("COMPILIUM_MC_ASSETS", str(_MC_DIR / "assets")))
MC_NATIVES = Path(os.environ.get("COMPILIUM_MC_NATIVES", str(_MC_DIR / "versions" / "Forge1.20.1" / "natives")))
CLIENT_1201_JAR = Path(os.environ.get("COMPILIUM_CLIENT_1201_JAR", str(_MC_DIR / "versions" / "1.20.1" / "1.20.1.jar")))


def build_classpath(forge_json: Path | None = None, forge_version: str = "47.4.29") -> str:
    if forge_json is None:
        raise ValueError("an explicit Forge profile is required")
    forge_data = json.loads(forge_json.read_text(encoding="utf-8"))
    if forge_data.get("id") != f"1.20.1-forge-{forge_version}":
        raise ValueError("Forge profile ID does not match requested Forge version")
    mc_data = json.loads(MC_VANILLA_JSON.read_text(encoding="utf-8"))
    seen: dict[str, Path] = {}
    # Forge profile libraries take precedence over the vanilla launcher profile.
    for lib in forge_data["libraries"]:
        path = MC_LIBRARIES / lib["downloads"]["artifact"]["path"]
        if not path.is_file():
            raise FileNotFoundError(f"Missing Forge profile library: {path.name}")
        key = ":".join(lib["name"].split(":")[:2])
        seen[key] = path
    for lib in mc_data["libraries"]:
        name = lib["name"]
        if (name.startswith("net.minecraftforge:") and ":1.20.1-47." in name) or "tlauncher" in name.lower():
            continue
        key = ":".join(name.split(":")[:2])
        if key in seen:
            continue
        art = lib.get("downloads", {}).get("artifact") or lib.get("artifact")
        if not art:
            continue
        path = MC_LIBRARIES / art["path"]
        if path.is_file():
            seen[key] = path
    entries = [str(p) for p in seen.values()]
    entries.append(str(CLIENT_1201_JAR))
    return os.pathsep.join(entries)


def build_command(
    game_dir: Path,
    world_name: str,
    mode: str,
    results_dir: Path,
    settle_ticks: int,
    measurement_ticks: int,
    extra_props: dict[str, str],
    jfr_path: Path | None = None,
    heap_mb: int = 2048,
    forge_json: Path | None = None,
    forge_version: str = "47.4.29",
) -> list[str]:
    lib_dir = str(MC_LIBRARIES).replace("\\", "/")
    cp = build_classpath(forge_json, forge_version)
    ignore_list = (
        "bootstraplauncher,securejarhandler,asm-commons,asm-util,asm-analysis,asm-tree,asm,"
        "JarJarFileSystems,client-extra,fmlcore,javafmllanguage,lowcodelanguage,mclanguage,"
        "forge-,1.20.1.jar"
    )
    module_path = os.pathsep.join([
        f"{MC_LIBRARIES}/cpw/mods/bootstraplauncher/1.1.2/bootstraplauncher-1.1.2.jar",
        f"{MC_LIBRARIES}/cpw/mods/securejarhandler/2.1.10/securejarhandler-2.1.10.jar",
        f"{MC_LIBRARIES}/org/ow2/asm/asm-commons/9.9.1/asm-commons-9.9.1.jar",
        f"{MC_LIBRARIES}/org/ow2/asm/asm-util/9.9.1/asm-util-9.9.1.jar",
        f"{MC_LIBRARIES}/org/ow2/asm/asm-analysis/9.9.1/asm-analysis-9.9.1.jar",
        f"{MC_LIBRARIES}/org/ow2/asm/asm-tree/9.9.1/asm-tree-9.9.1.jar",
        f"{MC_LIBRARIES}/org/ow2/asm/asm/9.9.1/asm-9.9.1.jar",
        f"{MC_LIBRARIES}/net/minecraftforge/JarJarFileSystems/0.3.19/JarJarFileSystems-0.3.19.jar",
    ])
    cmd = [
        str(JAVA_EXE),
        f"-Xms{heap_mb}M",
        f"-Xmx{heap_mb}M",
        "-XX:+UseG1GC",
        f"-Djava.library.path={MC_NATIVES}",
        "-Djava.net.preferIPv6Addresses=system",
        f"-DignoreList={ignore_list}",
        "-DmergeModules=jna-5.10.0.jar,jna-platform-5.10.0.jar",
        f"-DlibraryDirectory={lib_dir}",
        f"-Dneutral.benchmark.mode={mode}",
        f"-Dneutral.benchmark.settleTicks={settle_ticks}",
        f"-Dneutral.benchmark.measurementTicks={measurement_ticks}",
        f"-Dneutral.benchmark.resultsDir={results_dir}",
        "-Dneutral.benchmark.exitOnComplete=true",
    ]
    for k, v in extra_props.items():
        cmd.append(f"-D{k}={v}")
    if jfr_path is not None:
        cmd.append(f"-XX:StartFlightRecording=filename={jfr_path},settings=profile,dumponexit=true")
    cmd += [
        "-p", module_path,
        "--add-modules", "ALL-MODULE-PATH",
        "--add-opens", "java.base/java.util.jar=cpw.mods.securejarhandler",
        "--add-opens", "java.base/java.lang.invoke=cpw.mods.securejarhandler",
        "--add-exports", "java.base/sun.security.util=cpw.mods.securejarhandler",
        "--add-exports", "jdk.naming.dns/com.sun.jndi.dns=java.naming",
        "-cp", cp,
        "cpw.mods.bootstraplauncher.BootstrapLauncher",
        "--username", "Dev",
        "--version", f"1.20.1-forge-{forge_version}",
        "--gameDir", str(game_dir),
        "--assetsDir", str(MC_ASSETS),
        "--assetIndex", "5",
        "--uuid", "380df991f603344c9090380df991f603",
        "--accessToken", "0",
        "--userType", "mojang",
        "--width", "1280",
        "--height", "720",
        "--launchTarget", "forgeclient",
        "--fml.forgeVersion", forge_version,
        "--fml.mcVersion", "1.20.1",
        "--fml.forgeGroup", "net.minecraftforge",
        "--fml.mcpVersion", "20230612.114412",
        "--quickPlaySingleplayer", world_name,
    ]
    return cmd


def reset_world(world_template: Path, game_dir: Path, world_name: str) -> None:
    if not world_name or world_name in (".", "..") or Path(world_name).name != world_name or "/" in world_name or "\\" in world_name:
        raise ValueError("World name must be a single directory name")
    target = game_dir / "saves" / world_name
    if target.exists():
        raise ValueError("Refusing to replace an existing world; use a fresh isolated instance")
    if not world_template.is_dir():
        raise ValueError("World template does not exist")
    if target.resolve().is_relative_to(world_template.resolve()) or world_template.resolve().is_relative_to(target.resolve()):
        raise ValueError("World template and destination overlap")
    shutil.copytree(world_template, target, ignore=shutil.ignore_patterns("session.lock"))


def run_single(
    game_dir: Path,
    world_template: Path,
    world_name: str,
    mode: str,
    out_dir: Path,
    label: str,
    settle_ticks: int,
    measurement_ticks: int,
    extra_props: dict[str, str],
    capture_presentmon: bool = False,
    capture_jfr: bool = False,
    heap_mb: int = 2048,
    timeout_sec: int = 240,
    forge_json: Path | None = None,
    forge_version: str = "47.4.29",
) -> dict:
    if not label or label in (".", "..") or Path(label).name != label or "/" in label or "\\" in label:
        raise ValueError("Label must be a single file name")
    out_dir.mkdir(parents=True, exist_ok=True)
    results_dir = out_dir / f"{label}_results"
    if results_dir.exists() or (out_dir / f"{label}_stdout.log").exists():
        raise ValueError("Refusing to overwrite a previous trial; choose a fresh label")
    jfr_path = (out_dir / f"{label}.jfr") if capture_jfr else None
    pm_csv = (out_dir / f"{label}_presentmon.csv") if capture_presentmon else None
    cmd = build_command(game_dir, world_name, mode, results_dir, settle_ticks, measurement_ticks, extra_props, jfr_path, heap_mb, forge_json, forge_version)
    results_dir.mkdir(parents=True, exist_ok=False)
    reset_world(world_template, game_dir, world_name)

    stdout_log = out_dir / f"{label}_stdout.log"

    t0 = time.time()
    pm_proc = None
    with stdout_log.open("w", encoding="utf-8") as log_f:
        proc = subprocess.Popen(cmd, cwd=str(game_dir), stdout=log_f, stderr=subprocess.STDOUT)
        if capture_presentmon and PRESENTMON_EXE.is_file():
            time.sleep(5)
            pm_cmd = [
                str(PRESENTMON_EXE),
                "--process_id", str(proc.pid),
                "--session_name", "CompiliumBench",
                "--stop_existing_session",
                "--v2_metrics",
                "--no_console_stats",
                "--terminate_on_proc_exit",
                "--output_file", str(pm_csv),
            ]
            pm_log = (out_dir / f"{label}_presentmon.log").open("w", encoding="utf-8")
            pm_flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            pm_proc = subprocess.Popen(pm_cmd, stdout=pm_log, stderr=subprocess.STDOUT, creationflags=pm_flags)
        try:
            rc = proc.wait(timeout=timeout_sec)
        except subprocess.TimeoutExpired:
            proc.kill()
            if pm_proc:
                pm_proc.kill()
            raise RuntimeError(f"Trial {label} timed out after {timeout_sec}s")
        if pm_proc:
            try:
                pm_proc.wait(timeout=15)
            except subprocess.TimeoutExpired:
                pm_proc.kill()

    elapsed = time.time() - t0
    jsons = sorted(results_dir.glob("neutral-*.json"))
    latest_log = game_dir / "logs" / "latest.log"
    if latest_log.is_file():
        shutil.copy2(latest_log, out_dir / f"{label}_latest.log")
    return {
        "label": label,
        "returncode": rc,
        "elapsedSec": round(elapsed, 2),
        "resultJson": str(jsons[0]) if jsons else None,
        "presentmonCsv": str(pm_csv) if pm_csv and pm_csv.is_file() else None,
        "jfr": str(jfr_path) if jfr_path and jfr_path.is_file() else None,
        "latestLog": str(out_dir / f"{label}_latest.log") if (out_dir / f"{label}_latest.log").is_file() else None,
    }


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--game-dir", required=True)
    p.add_argument("--world-template", required=True)
    p.add_argument("--world-name", default="BenchWorld")
    p.add_argument("--mode", default="stationary")
    p.add_argument("--out-dir", required=True)
    p.add_argument("--label", default="trial")
    p.add_argument("--settle-ticks", type=int, default=600)
    p.add_argument("--measurement-ticks", type=int, default=1200)
    p.add_argument("--prop", action="append", default=[], help="key=value JVM property")
    p.add_argument("--presentmon", action="store_true")
    p.add_argument("--jfr", action="store_true")
    p.add_argument("--heap-mb", type=int, default=2048)
    p.add_argument("--forge-json", type=Path, required=True, help="Forge version profile matching --forge-version")
    p.add_argument("--forge-version", default="47.4.29", help="Forge version matching the supplied profile")
    args = p.parse_args()
    extra = {}
    for item in args.prop:
        k, v = item.split("=", 1)
        extra[k] = v
    summary = run_single(
        Path(args.game_dir), Path(args.world_template), args.world_name, args.mode,
        Path(args.out_dir), args.label, args.settle_ticks, args.measurement_ticks,
        extra, args.presentmon, args.jfr, args.heap_mb,
        forge_json=args.forge_json, forge_version=args.forge_version,
    )
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
