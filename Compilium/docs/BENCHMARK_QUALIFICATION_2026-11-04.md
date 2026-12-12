# Benchmark qualification checkpoint — 2026-11-04

Recorder: PARTIAL. A/A and A/B: NOT RUN. Performance: NOT MEASURED.
Optimization: NONE. Release: NO-GO. The earlier runtime session remains
partial evidence only for its own different configuration.

The recorder is opt-in and rejects observed pause, focus loss, world changes,
non-monotonic timestamps and incomplete captures. It keeps long intervals.
The external validator requires a completed valid session, 1,200 motion
samples, at least 600 frame intervals and consistent percentiles. Stationary
motion thresholds are 0.01 blocks and 0.1 degrees; sampling does not rule out
movement between ticks or changes in the scene. Abrupt termination can leave
no file. Frame intervals are CPU-side render-event cadence, not GPU timing.

Offline Java tests exercised the recorder, boundaries and a 99-by-10-ms plus
one-by-1,000-ms deterministic stall and checked output integrity. The Python
smoke uses 594 10-ms and six 1,000-ms intervals: elapsed FPS 50.251256,
slowest-1% FPS 1, P95/P99 10 ms, worst 1,000 ms. These are synthetic tests,
not Minecraft qualification or recorder overhead measurements. Eight production
Java tests, six recorder Java tests, and 15 Python tests passed. The recorder
was reobfuscated and its separate JAR checked for production classes; unchanged
production code was not repackaged.

Fresh staged instances and their metadata are under
`<workspace-root>\benchmark-qualification-20261104`. The three
actual mod inventories were hashed: controls have only Embeddium and recorder;
treatment adds Compilium. Recorder SHA-256:
`883D21C2571D14481199D19BA304F3FE23B47D93CFFB3D83775C18CDE5292773`;
Embeddium: `EED3D1325F2ACC2FD4E69BB495E5CCB91D962126AC5330F0582EBC2A3DAF47FB`;
Compilium: `BD5B43CE78E97286CE0342819F42B28F6516C649D2D86864ABFE27BD6E4DC4B2`.
Copied world tree hash at preparation:
`d5d3c0263d1a76bcfdbbedfb9a4c62aab24d85d558b654ac1beb3b88d75c70d5`.
The view/grounding and live loaded-mod list remain unverified. The previous
recorder build output at the module's build/libs path was overwritten during
the recorder rebuild; no matching copy of its prior documented BC9A... hash
was found in the Compilium project tree. The known-good production JAR was not
overwritten.

Manual Forge launcher registration, an authenticated launch, a grounded golden
world snapshot, recorder smoke, and interleaved repeated A/A runs are required
next. Check invalid outputs and logs before analyzing. Follow A/A with A/B only
if the recorder and noise floor are credible. No profiling evidence exists to
rank optimization opportunities or justify production changes.
