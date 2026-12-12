# Recovery validation report

The requested dev.6 source baseline was not recovered: the specified tree is an older unrelated state and the separate integration checkout contains uncommitted dev.8 work. Existing dev.7 and dev.8 artifacts were preserved. The candidate below is therefore distinctly labeled as a dev.8 crash fix, not a reconstructed dev.7.

- Java 17, ForgeGradle, offline `build verifyProductionJar --rerun-tasks`: PASS; 168 main Java tests and 10 neutral recorder tests passed. This was a forced rebuild, not a clean build; existing build artifacts were preserved.
- Python unittest discovery: 22 passed.
- Production JAR packaging verification: PASS, including the new exact StringSplitter field mapping gate, exclusion checks and refmap presence. This does not verify all mixin target application.
- Logo in JAR and metadata path checked; logo hash matches the supplied original.
- `compilium-1.0.0-dev.8-crashfix.1.jar`: 1,093,784 bytes; SHA-256 `3df42751fc5413b3f98c63b724274411268a188abeab244c6fe9461069eef00d`.
- Clean build, full target/descriptor verification, comprehensive optional-dependency classloading, dependency/license transitive audit, JMH and requested four-policy trace comparisons: NOT completed. Existing synthetic tests do not demonstrate Minecraft FPS gains.
- Runtime startup, shader, mod compatibility, performance and release qualification: NOT run. No game was launched.

Successful offline checks do not establish safety of all existing experimental optimizations, other production mixin targets or shader integrations. Repeat the reported startup before claiming the fix works; see `manual-test-checklist-dev7.md`.
