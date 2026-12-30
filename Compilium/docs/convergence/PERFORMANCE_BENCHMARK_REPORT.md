# Performance benchmark report

## Recovered hot-path workload

Three alternating forks per version, Java 17.0.17, -Xms512m -Xmx512m -XX:+UseG1GC, 5 warm-up rounds and 10 measured rounds of 200,000 operations per kernel. The table reports median of three fork means (ns/op) and ranges across those means. The same existing harness ran against recovered baseline and the integrated source before license-only packaging normalization. It does not exercise transformed Minecraft or newly integrated runtime Mixin paths.

| Kernel | Baseline median (range) | Integrated median (range) | Difference |
|---|---:|---:|---:|
| config_snapshot_access | 4.944 (4.808–5.441) | 5.056 (4.633–5.238) | +2.3% |
| font_width_cache_hit | 4.065 (3.884–4.984) | 4.243 (3.880–5.572) | +4.4% |
| particle_skip_empty_bucket | 1.098 (0.927–1.135) | 0.985 (0.920–1.036) | -10.3% |
| particle_cosmetic_budget | 0.673 (0.547–0.857) | 0.604 (0.584–0.720) | -10.3% |
| entity_distance_scale_eval | 1.279 (1.247–1.378) | 1.284 (1.242–1.420) | +0.3% |
| block_entity_distance_check | 2.513 (2.498–2.569) | 2.550 (2.494–6.825) | +1.5% |
| compact_vertex_decode | 1.132 (1.122–1.133) | 1.120 (1.120–1.126) | -1.0% |
| adaptive_engine_observe | 76.126 (70.484–84.277) | 73.526 (72.431–88.075) | -3.4% |
| disabled_texture_diagnostics | 0.742 (0.739–0.985) | 0.743 (0.720–1.278) | +0.3% |
| hud_disabled_overhead | 7.166 (4.540–9.193) | 5.700 (5.521–7.316) | -20.5% |
| hud_enabled_collection | 1.884 (1.816–3.829) | 4.224 (1.228–4.820) | +124.2% |
| hud_stats_calculation | 1296.921 (1227.528–1476.672) | 1247.350 (1237.953–1354.953) | -3.8% |
| hud_formatting_detailed | 93.997 (79.198–104.104) | 93.159 (85.782–106.363) | -0.9% |
| hud_graph_data_prep | 44.454 (40.282–47.148) | 39.365 (38.489–39.994) | -11.4% |
| particle_provider_cache_hit | 7.657 (6.665–8.985) | 6.787 (6.580–8.074) | -11.4% |

The initial block_entity_distance_check run was slower in the integrated fork; two alternating repeats reduced the median difference to +1.5%. Its reobfuscated production class is byte-identical. The existing HUD/CAIE recorder classes and all CAIE classfiles remain byte-identical. The HUD enabled collection kernel was especially variable and required a focused repeat.

## Focused recorder investigation

Three forks per artifact; 10 warm-ups and 10 batches of one million operations, Java 17 with -Xms128m -Xmx128m -XX:+UseG1GC. Each batch resets recorder and submits identical monotonically increasing timestamps. Allocation uses ThreadMXBean around the measured operations. All 60 batch checksums equal 414331165718085632.

| Artifact | Fork median times (ns/op) | Median of fork medians (ns/op) | Total measured allocation |
|---|---|---:|---:|
| baseline | 4.648, 4.670, 4.680 | 4.670 | 648 bytes across 30 million measured ops |
| candidate | 4.548, 4.729, 4.717 | 4.717 | 648 bytes across 30 million measured ops |

The focused recorder median differs by about +1.0% (4.670 vs 4.717 ns/op), far smaller than the variable multi-kernel fork difference. Both artifact classes are byte-identical with identical functional checksums and allocation. This is consistent with workload context and JIT/timer variation rather than a newly introduced recorder algorithm cost. No game performance superiority can be inferred.

## New component workloads

FerriteCore and ModernFix synthetic allocation/object graph benchmarks are documented in MEMORY_BENCHMARK_REPORT.md. ImmediatelyFast's GL fixture verifies actual buffer data/state for 12 uploads, rather than claiming performance improvement. Complete comparison against standalone upstream installations and the equivalent standalone combination requires a compatible runtime workload and has not been run due to the explicit Minecraft launch restriction.

The complete harness gives means, standard deviations, within-fork approximate confidence intervals, GC count/time and approximate heap deltas. It does not export per-operation percentiles or correctness checksums for each kernel. The independent focused and component fixtures provide checksums for their workloads. Across the existing harness, large HUD-statistics and formatting heap deltas are measured approximations rather than retained-memory measurements. Tail latency, whole-game FPS, startup time and server tick performance remain unmeasured. No extrapolation of synthetic benchmarks into game improvement is justified.

Raw six harness JSON files, focused recorder CSV and source, and component fixtures are retained in evidence/benchmarks and development source evidence.
