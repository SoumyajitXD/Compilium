"""Check a packaged, reobfuscated Compilium JAR against the approved Dev.1 artwork."""

import argparse
import hashlib
import struct
from pathlib import Path
from zipfile import ZipFile


GUI_RESOURCE = "assets/compilium/textures/gui/logo.png"
GUI_SHA256 = "22cf8b9c3cac2c3901be8b4ef764c8199769a736da97c0d293b8b671b85ae27b"
ROOT_RESOURCE = "compilium-logo.jpg"
ROOT_SHA256 = "a5953cf78ff6e52bea1c33e8755202c8f7256d8eb669e886ff31b848796ef207"
SCREEN_CLASS = "org/embeddedt/embeddium/gui/EmbeddiumVideoOptionsScreen.class"


def check(condition, message):
    if not condition:
        raise ValueError(message)


def unique_entry(archive, name):
    matches = [entry for entry in archive.infolist() if entry.filename.casefold() == name.casefold()]
    check(len(matches) == 1 and matches[0].filename == name, f"Missing or conflicting entry: {name}")
    return archive.read(matches[0])


def verify(jar_path):
    with ZipFile(jar_path) as archive:
        check(archive.testzip() is None, "JAR entry CRC validation failed")
        png = unique_entry(archive, GUI_RESOURCE)
        jpg = unique_entry(archive, ROOT_RESOURCE)
        check(hashlib.sha256(png).hexdigest() == GUI_SHA256, "Unexpected or stale GUI texture")
        check(hashlib.sha256(jpg).hexdigest() == ROOT_SHA256, "Approved original JPG changed")
        check(png.startswith(b"\x89PNG\r\n\x1a\n") and png[12:16] == b"IHDR", "Invalid PNG header")
        check(struct.unpack(">II", png[16:24]) == (80, 80), "Unexpected GUI texture dimensions")
        screen = unique_entry(archive, SCREEN_CLASS)
        check(b"compilium" in screen and b"textures/gui/logo.png" in screen, "GUI texture reference missing")
        metadata = unique_entry(archive, "META-INF/mods.toml").decode("utf-8")
        check(metadata.count('logoFile="compilium-logo.jpg"') == 2, "Mod-list logo metadata changed")
    print(f"Branding checks passed: {jar_path.name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path, help="Path to final reobfuscated JAR")
    args = parser.parse_args()
    verify(args.jar)
