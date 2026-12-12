# dev.9 validation report

**Experimental candidate; not runtime-qualified or release-ready.** Java 17 offline `clean build verifyProductionJar` passed after correcting the timing of a new adaptive test: 169 main tests, 10 recorder tests, and a reobfuscated production JAR. Python unittest discovery passed 22 tests. Mixin annotation processing generated the refmap. One unrelated Forge API deprecation warning and deprecated Gradle feature warnings remain.

The new ASM task passed 14 configured mixins and 33 static checks against Forge 47.4.29 SRG classes. It previously rejected the actual incorrect LevelRenderer instruction target. It does not apply transformations, test all target counts, signatures, injection semantics or mod interactions, or cover deliberately constructed malformed mapping/descriptor/missing-class fixtures; see `production-mixin-audit-dev9.md`. The origin of the missing shadow remapping is not fully established. No optional-mod classloading harness was run. Build and static checks are not proof of in-game crash resolution.

The existing synthetic trace lab ran, but its named historical policies are simulations and its DEV8_CAIE policy differs from crashfix runtime; it is not the requested four-policy comparison. Synthetic traces are not Minecraft FPS data. JMH, rigorous reproducibility, independent transformation, full reference license/transitive dependency and feature-level lifecycle audits remain outstanding unless recorded separately. No game was launched and no runtime or performance gains are claimed.

Artifact: `compilium-1.0.0-dev.9.jar`, 1,093,992 bytes, SHA-256 `fbb7ed02e6b5f2e1911e40d441a8f8d4009e8b747aece85956948fc52d8e5e2b`. ZIP payload compressed bytes: classes 211,103; supplied logo 845,725; metadata/refmap/resources 4,486; ZIP overhead accounts for the remainder. No nested JARs. JAR logo SHA-256 matches source `d15a9a3e125a19b0c5dcbcbe2075addfd4522d344965efb59b8613424212feff`; previous recovery reported a match to the supplied original. No original logo was modified.

Verdicts: SOURCE-RECOVERED yes, with exact historical dev.6 source unavailable; BUILD-READY yes for experimental offline build; PRODUCTION-MIXINS-VERIFIED no; CRASH-FIX-IMPLEMENTED yes, not runtime-proven; OFFLINE-VALIDATED partial; RUNTIME-READY experimental manual testing only; RUNTIME-VALIDATED no; PERFORMANCE-VALIDATED no; RELEASE-READY no.

## Limited JMH smoke run

Java 17 JMH 1.37, one fork, two 1-second warmups, three 1-second measurements, GC profiler, one thread: font-width synthetic baseline vs cache lookup averaged 21.743 vs 7.966 ns/op at the 0.95 hit-rate parameter, and 25.056 vs 19.715 ns/op at 0.50. GC profiler reported approximately 0.006 MB/s and no collections in these short runs. Three samples and one fork are insufficient for a robust conclusion, especially the noisy 0.50 result. These are microbenchmarks, not game FPS. The full benchmark suite and rigorous performance qualification remain outstanding.
