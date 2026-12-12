"""Identify duplicate Forge renderer mod IDs before launching Minecraft.

Checks top-level JARs in one mods directory. Does not inspect nested JARs or
other instance directories and cannot guarantee compatibility. Python 3.11+.
"""
import argparse
from pathlib import Path
import sys
import tomllib
from zipfile import BadZipFile, ZipFile


def inspect(directory: Path):
    owners = {name: [] for name in ("compilium", "embeddium", "rubidium")}
    errors = []
    for path in sorted(directory.glob("*.jar")):
        try:
            with ZipFile(path) as jar:
                try:
                    raw = jar.read("META-INF/mods.toml")
                except KeyError:
                    continue
            data = tomllib.loads(raw.decode("utf-8"))
            mods = data.get("mods", [])
            if not isinstance(mods, list):
                raise ValueError("mods is not an array")
            ids = {item.get("modId") for item in mods if isinstance(item, dict)}
            for name in owners:
                if name in ids:
                    owners[name].append(path.name)
        except (OSError, BadZipFile, UnicodeError, ValueError, tomllib.TOMLDecodeError) as exc:
            errors.append(f"{path.name}: {type(exc).__name__}")
    conflicts = {name: paths for name, paths in owners.items() if len(paths) > 1}
    return owners, conflicts, errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mods_dir", type=Path)
    args = parser.parse_args()
    if not args.mods_dir.is_dir():
        parser.error("mods_dir must be an existing directory")
    owners, conflicts, errors = inspect(args.mods_dir)
    for name, paths in owners.items():
        print(f"{name}: {', '.join(paths) if paths else '(not found)'}")
    for name, paths in conflicts.items():
        print(f"Duplicate Forge mod ID {name}: {', '.join(paths)}.", file=sys.stderr)
    if conflicts:
        print("Compilium already includes Embeddium and a Rubidium compatibility ID. "
              "Remove separate Embeddium or Rubidium JARs, or retain only one copy "
              "of Compilium, then check again. Do not remove unrelated extensions "
              "without checking their requirements.", file=sys.stderr)
    for error in errors:
        print(f"Could not inspect {error}", file=sys.stderr)
    if errors:
        return 2
    return 1 if conflicts else 0


if __name__ == "__main__":
    raise SystemExit(main())
