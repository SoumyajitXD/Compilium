# dev.10 validation report

**Partial experimental candidate; not runtime-qualified or release-ready.** The dev.9 baseline was bf8d9fe, with the supplied JAR SHA-256 matching its report. The supplied logs are older and identify dev.8; they do not test the dev.9 fix.

Java 17, Gradle 8.8, offline: two separate clean `build verifyProductionJar` runs passed on the final package. Both SHA-256 values were `e99a1fa55669efca4cc685edc9fa226068a73a92bb96138920e711a71b998f68`. This establishes repeatability in this environment, not across machines. Main tests: 178 passed; recorder tests: 10 passed; Python unittest: 22 passed. One Forge deprecation warning and Gradle deprecation warnings remain. Static mixin verification passed 14 mixins and 55 checks, including five negative mutations. Actual transformation, complete injection counts and the other requested fixtures remain unverified. See `production-mixin-audit-dev10.md`.

Production JAR: 1,104,111 bytes; version 1.0.0-dev.10, declared Embeddium range [0.3.31,0.4), original logo SHA-256 `d15a9a3e125a19b0c5dcbcbe2075addfd4522d344965efb59b8613424212feff`, project license included in META-INF, no nested JARs. Third-party and reference license audit is incomplete; no reference code was intentionally bundled.

JMH 1.37 on Java 17, 2 forks, 2 warmup and 3 measurement iterations of 1 second, GC profiler: synthetic block-entity distance baseline 4.440 ns/op and fast path 4.407 ns/op; confidence intervals overlap, normalized allocation below measurement resolution. This is a neutral microbenchmark result, not an in-game gain. The existing font and particle fixtures have miss-rate limitations described in `adaptive-engine-design.md`. Full JMH coverage remains pending.

The synthetic replay ran with renamed SIM policies. It assumes action effects and does not implement the genuine four-policy comparison against bf8d9fe. No game, optional-mod runtime, shader transition, rendering, GPU, or FPS test was performed. A trustworthy isolated Mixin application harness has not been established. Follow `manual-test-checklist-dev10.md` before any runtime conclusion.

Verdicts: BUILD-READY yes for this experimental candidate; PRODUCTION-MIXINS-VERIFIED no; COMPATIBILITY-ARCHITECTURE-COMPLETE no; OFFLINE-VALIDATED partial; RUNTIME-READY experimental manual testing only; RUNTIME-VALIDATED no; PERFORMANCE-VALIDATED no; RELEASE-READY no.
