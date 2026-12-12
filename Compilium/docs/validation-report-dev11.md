# Validation report — dev.11

Experimental, incomplete candidate; not runtime-qualified or release-ready. Baseline branch `dev/compatibility-rendering-dev10` at `a618453`; prior dev.10 JAR SHA-256 matched `e99a1fa55669efca4cc685edc9fa226068a73a92bb96138920e711a71b998f68`. Supplied log files dated 2026-12-07 06:12 identify dev.8, not a new dev.10 crash.

Two Java 17 offline `clean build verifyProductionJar` runs passed and produced identical SHA-256 `08e052599365a526671ba8f23c6909a7d9922f98a4b4992bef6ac5da097c2661`, size 1,108,885 bytes. Main Java tests: 181; recorder: 10; Python: 22. Static production verifier: 14 mixins, 55 checks and eight rejected malformed fixtures. JAR includes META-INF/LICENSE and original logo SHA-256 `d15a9a3e125a19b0c5dcbcbe2075addfd4522d344965efb59b8613424212feff`; no nested JARs. This is package inspection, not a complete transitive license review.

No actual Mixin transformation, optional-mod game run, shader run or gameplay test was performed. No dev.11 targeted performance measurement or genuine historical four-policy replay was completed. The dev.10 block-entity microbenchmark was neutral and does not support a performance claim. Verifier scope and unsuccessful bootstrap attempt are detailed in production-mixin-audit-dev11.md.

| Gate | Result | Missing work |
|---|---|---|
| A compatibility registry | PARTIAL | All-feature integration, versions, partial APIs and complete transitions |
| B entity system | PARTIAL | Categories, identifiers, exceptions, safe renderer-specific rules |
| C block entities | PARTIAL | Interactive exemption editing, comprehensive renderer and runtime tests |
| D leaves | FAIL | Verified safe hook, implementation, fixtures and measurements |
| E protected/adaptive | PARTIAL | Full lifecycle, migration and stacked-action qualification |
| F production validation | PARTIAL | Fourth fixture category, broader verifier and actual transformation |
| Four-policy replay | FAIL | Historical isolated production policy and faithful shared adapter |
| Reproducible build | PASS | Two clean local builds matched |

BUILD-READY: yes for experimental candidate. PRODUCTION-MIXINS-VERIFIED: no. COMPATIBILITY-ARCHITECTURE-COMPLETE: no. OFFLINE-VALIDATED: partial. RUNTIME-READY: manual experimental testing only. RUNTIME-VALIDATED: no. PERFORMANCE-VALIDATED: no. RELEASE-READY: no.
