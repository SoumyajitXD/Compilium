# Source recovery: dev.9

Canonical development checkout: `<workspace-root>\Compilium-git-integration`, branch `dev/production-hardening-dev9`. Local checkpoint `ed399aa` records the previously tracked and untracked source changes on top of `4bb3628`. Historical `dist` JARs and recorder results were deliberately excluded from the commit and remain in place, untracked. No remote push was made.

The sibling `CompiliumForge1.20.1` is the older non-Git project and contains the supplied exploded reference mods, development runs and generated build data. It was not overwritten. The integration checkout contains the later dev.8 implementation, development and testing tools, and dev.1–dev.8 JARs. The exact historical dev.6 source has not been established. The earlier recovery snapshot is described in `cleanup-manifest.md`; it is not proof of exact historical provenance.

The supplied crashfix.1 JAR SHA-256 is `3df42751fc5413b3f98c63b724274411268a188abeab244c6fe9461069eef00d`. Its reported StringSplitter accessor fix is present in this checkout. Source similarity and selected class/refmap inspection are not a byte-for-byte reconstruction of the original build environment. Original crash logs and reference artifacts remain unchanged.
