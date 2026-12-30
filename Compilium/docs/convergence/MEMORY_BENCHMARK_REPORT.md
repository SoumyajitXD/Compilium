# Memory and allocation benchmarks

Two isolated synthetic fixtures demonstrate selected mechanisms under Java 17. They are not equivalent to modpack retained heap or actual Minecraft startup.

## FerriteCore retained object-graph fixture

Constructs 100,000 pairs of private-style boolean arrays and strings with 64 value patterns and the same checksum (146316700595856). Separate JVMs, -Xms192m -Xmx192m -XX:+UseG1GC, 3 warmups and 7 measured trials each.

| Metric | Vanilla-value fixture | Adapted deduplication |
|---|---:|---:|
| Distinct arrays retained | 100,000 | 64 |
| Distinct strings retained | 100,000 | 64 |
| Median construction time | 5.907 ms | 4.889 ms |
| Observed range | 1.351–20.614 ms | 4.257–30.095 ms |
| Measured trials | 7 | 7 |

Each group retains identical value patterns. The retained identity counts are measured; retained bytes, peak heap, allocation rate and GC pause effects are not measured in this fixture. Timing variability is substantial and a single JVM fork per variant is insufficient for speed superiority.

Evidence: evidence/ferritecore/baseline-fixture.csv, deduplicated-fixture.csv and src/devBenchmark/java/com/soumyajit/compilium/ferritecore/FerriteMemoryFixture.java.

## ModernFix backing array allocation

# ModernFix registry allocation fixture

Synthetic insertion of 4,096 sequential registry IDs, each with a pre-existing Integer, into initially empty fastutil 8.5.9 ObjectArrayList. The baseline path calls list.size(i + 1) directly. The integrated path invokes RegistryListUtil.setSizeSmart(list, i + 1). Both assign the same object to an identical ID. Three warm-up iterations per implementation, nine measured iterations per implementation with alternating order within a single Java 17 VM, -Xms64m -Xmx128m. The fixture measures elapsed insertion time and current-thread allocated bytes with com.sun.management.ThreadMXBean.

| Metric | Original list growth | Geometric backing growth |
|---|---:|---:|
| Samples | 9 | 9 |
| Median elapsed | 5,434,100 ns | 49,100 ns |
| Min elapsed | 4,648,200 ns | 42,900 ns |
| Max elapsed | 6,542,600 ns | 228,300 ns |
| Median allocated bytes | 33,636,352 | 32,976 |
| Final backing capacity | 4,096 | 4,096 |
| Logical size | 4,096 | 4,096 |
| Correctness checksum (all iterations) | 8,386,560 | 8,386,560 |

The fixture demonstrates an allocation mechanism specific to repeated ObjectArrayList.size calls with the same final backing capacity at a power-of-two logical size. Final retained heap is unmeasured; other logical sizes can retain extra backing capacity under geometric growth. Thread allocation includes incidental JIT/test activity, is not process memory or peak heap, and does not model Forge registry maps or real modpack startup. The fixture compares the relevant baseline API to the adapted upstream helper; equivalent full runtime baseline/standalone/combined installations were not launched. It cannot establish a full game performance gain, startup time, FPS, retained heap, world correctness or cross-component runtime equivalence.

Raw evidence: registry-growth-benchmark.csv and RegistryGrowthBenchmark.java.



The two mechanisms target different structures. These sample-level improvements cannot be added nor extrapolated into whole-game heap savings. A full runtime benchmark needs consistent worlds, modpacks, heap flags, lifecycle, warmup, allocation profiles and post-GC object graphs. Existing HUD heap values are local JVM measurements only.
