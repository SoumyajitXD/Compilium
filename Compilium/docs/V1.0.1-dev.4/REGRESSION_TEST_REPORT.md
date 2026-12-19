# Regression gates

Java 17 Gradle offline root test and verifyProductionJar passed 212 tests. Root static verification passed 63 checks across 15 mixins and rejected nine negative cases. This verifies the separate root build. Integrated renderer test and reobfJar passed 406 tests. XML totals show zero failed, errored or skipped in either tree. Python pytest scripts/test_oculus_contract_audit.py scripts/tests passed 31 tests and three subtests. Standalone OpenGLLab passed 17 fixtures on UHD 730 driver 32.0.101.7085 in a hidden GL 3.3 context. These exercise generic GL and renderer fixtures, excluding live Oculus.

Intermediate renderer failures identified an overly broad stacking prohibition and a new HUD row. Independent zero-cost ownership was restored and the test now checks row content. A second run revealed renderer reload discarded compatible shader-off history. The fix filters portable history. Final rerun passed. Coverage includes configuration migration, low-FPS 5 and 10 collection, pause and resume, partial reversal, permissions, shader owners, stale queries, fallback recovery, adverse and ineffective trials, repeat aborts, wrapped timestamps and insufficient HUD counts.

## Controller replay

Each row represents 150 two-second windows, aggressive profile, 150 FPS, one reversible zero-cost probe. Timing is median ns/window over 45 batch-series runs including classification and supervisor checks. A/R/B/O are accepted, rejected, reversals and oscillation trips. Phase seconds in order are observing, applied including settling, retained, cooldown, degraded and fallback. V counts active probe while unauthorized, insufficient or tripped. Both versions use identical external safety monitoring. These direct controller runs exclude automatic client recovery and lifecycle callbacks. Classification is the final rich signal label. CPU designates a synthetic low-GL proxy. Mixed combines high entity and particle activity with high GL. Moving uses weight 0.5. Changing alternates buckets every three windows. Gain reduces 16 ms to 11 ms.

|Scenario|Dev|A/R/B/O|Phase seconds|ns/window|Classification|V|
|---|---|---|---|---:|---|---:|
|stationary|3|0/0/0/0|[300, 0, 0, 0, 0, 0]|397|UNKNOWN|0|
|moving|3|0/2/2/1|[6, 12, 0, 16, 0, 266]|460|GPU_PRESSURE_SUSPECTED|0|
|cpu|3|0/2/2/1|[6, 12, 0, 16, 0, 266]|167|CPU_PRESSURE_SUSPECTED|0|
|gpu|3|0/2/2/1|[6, 12, 0, 16, 0, 266]|137|GPU_PRESSURE_SUSPECTED|0|
|mixed|3|0/2/2/1|[6, 12, 0, 16, 0, 266]|230|MIXED|0|
|changing|3|0/2/2/1|[10, 6, 0, 16, 0, 268]|130|GPU_PRESSURE_SUSPECTED|0|
|insufficient|3|0/0/0/0|[300, 0, 0, 0, 0, 0]|336|UNKNOWN|0|
|contaminated|3|0/2/2/1|[6, 4, 0, 16, 0, 274]|143|GPU_PRESSURE_SUSPECTED|0|
|gain|3|1/0/0/0|[4, 6, 290, 0, 0, 0]|1004|GPU_PRESSURE_SUSPECTED|0|
|stationary|4|0/0/0/0|[300, 0, 0, 0, 0, 0]|196|UNKNOWN|0|
|moving|4|0/3/3/0|[234, 18, 0, 48, 0, 0]|652|GPU_PRESSURE_SUSPECTED|0|
|cpu|4|0/3/3/0|[234, 18, 0, 48, 0, 0]|344|CPU_PRESSURE_SUSPECTED|0|
|gpu|4|0/3/3/0|[234, 18, 0, 48, 0, 0]|331|GPU_PRESSURE_SUSPECTED|0|
|mixed|4|0/3/3/0|[234, 18, 0, 48, 0, 0]|307|GPU_PRESSURE_SUSPECTED|0|
|changing|4|0/4/4/0|[238, 10, 0, 52, 0, 0]|257|GPU_PRESSURE_SUSPECTED|0|
|insufficient|4|0/0/0/0|[300, 0, 0, 0, 0, 0]|166|UNKNOWN|0|
|contaminated|4|0/3/3/0|[240, 12, 0, 48, 0, 0]|254|GPU_PRESSURE_SUSPECTED|0|
|gain|4|1/0/0/0|[4, 6, 290, 0, 0, 0]|553|GPU_PRESSURE_SUSPECTED|0|

Dev.4 spends more time evaluating real windows in deficit cases because Dev.3 stopped work after fallback. Overhead includes this difference. The fourth attempt in the changing replay followed a different bucket. No replay violated the monitored invariants. These tests cannot identify visual artifacts or actual frame pacing.
