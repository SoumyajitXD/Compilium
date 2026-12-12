# RC.2 Equivalence Report — Compilium V1.0.0

## Byte-for-Byte Equivalence

The exported `compilium-1.0.0.jar` is **byte-for-byte identical** to the developer-tested `compilium-1.0.0-rc.2.jar`:

| Artifact | Size (bytes) | SHA-256 |
| --- | --- | --- |
| `releases/V1.0.0/compilium-1.0.0.jar` | `2,495,502` | `c20c4729c111910285a27e5bb9c89eff217c6a04e4eab97877cc59d929edff23` |
| `releases/V1.0.0-rc.2/compilium-1.0.0-rc.2.jar` | `2,495,502` | `c20c4729c111910285a27e5bb9c89eff217c6a04e4eab97877cc59d929edff23` |
| `releases/V1.0.0-stabilization-checkpoint/unqualified-final-build.jar` | `2,495,502` | `c20c4729c111910285a27e5bb9c89eff217c6a04e4eab97877cc59d929edff23` |
| `CompiliumForge1.20.1/genesis-renderer/build/libs/compilium-1.0.0.jar` | `2,495,502` | `c20c4729c111910285a27e5bb9c89eff217c6a04e4eab97877cc59d929edff23` |

*(Note: The earlier pre-RC.2 `V1.0.0` JAR at `2,494,255` bytes / `6dc37e08...` was preserved in `releases/V1.0.0-stabilization-checkpoint/previous-v1-release-20261212.zip` and `original-tested.jar`.)*

## Isolated Source Rebuild Comparison

Rebuilding `source/compilium-1.0.0-source.zip` (`53f6138:Compilium`) in an isolated directory with JDK `17.0.17.10-hotspot` produced `2,495,774` bytes (SHA-256 `c9377894a4c226ea987571c4da75129fa173ce6f225f2686e56099b97903b98f`).

Entry-by-entry comparison against RC.2 (`1,159` entries in both):
- **Missing / Extra Entries**: `0`
- **Class / JSON / TOML / PNG Size Differences**: `0`
- **Text Line-Ending Differences (LF vs CRLF, 7 files)**: `COMPILIUM-LICENSE`, `COMPILIUM-THIRD-PARTY-NOTICES.md`, `COPYING`, `COPYING.LESSER`, `icon.svg`, `META-INF/accesstransformer.cfg`, `README.md`.

**Verdict**: Byte-for-byte equivalent for the final `compilium-1.0.0.jar` export; structurally and bytecode-equivalent for the clean source archive rebuild.
