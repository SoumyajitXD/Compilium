# Offline performance

Java 17.0.17 Temurin on the same i3-12100 host, -Xms256m -Xmx256m -XX:+UseG1GC. Compile tools/EquilibriumLab.java against the integrated Dev.4 JAR. Run EquilibriumLab with only the lab and the selected JAR on the classpath, passing 3 or 4. The first series used 12 warm-up rounds in order 344334. The second used -Xbatch -Dwarmups=48 in order 433443. Each version has three independent processes × 15 measured rounds per series. Each row aggregates 45 round averages. P95 is nearest-rank, SD is sample dispersion, throughput derives from median time. Allocation uses current-thread allocated bytes. See measurements for raw results.

The recorder holds 8192 endpoints after 12000 synthetic writes. Each round performs 2000 rolling 15 s copies, 1000 extractions on 512 frames, 200 summaries of 2400 frames and 10000 window validations. Workload and check sums match across versions.

|Series|Operation|Dev|Median ns|P95 ns|Mean ns|SD ns|M ops/s|Median B/op|
|---|---|---|---:|---:|---:|---:|---:|---:|
|b|15 s copy|3|8966.75|9365.30|9076.48|487.06|0.112|0|
|b|Features|3|5461.10|9164.40|5983.21|1230.18|0.183|528|
|b|Statistics|3|28161.50|47741.00|31359.69|7313.39|0.036|632|
|b|Validation|3|245.49|436.25|255.40|98.27|4.073|1208|
|b|15 s copy|4|436.10|574.60|421.69|105.64|2.293|0|
|b|Features|4|6796.10|9361.20|7141.05|1398.05|0.147|528|
|b|Statistics|4|35525.50|54864.50|37667.69|9751.40|0.028|632|
|b|Validation|4|83.14|228.80|96.03|54.81|12.028|200|
|repeat|15 s copy|3|9558.10|11958.80|9852.37|1060.27|0.105|0|
|repeat|Features|3|8632.00|12930.10|8436.20|2000.51|0.116|528|
|repeat|Statistics|3|48475.50|68956.50|47746.34|14844.31|0.021|632|
|repeat|Validation|3|300.73|4131.38|646.00|1242.48|3.325|1208|
|repeat|15 s copy|4|391.95|542.80|368.88|121.18|2.551|0|
|repeat|Features|4|6634.60|9597.50|7250.57|2191.69|0.151|528|
|repeat|Statistics|4|36035.50|60859.50|40214.47|10812.72|0.028|632|
|repeat|Validation|4|113.66|5813.97|556.27|1668.31|8.798|200|

Binary search over chronological endpoints replaces a linear scan and reuses the wrapped copy. Median speedup was 20.6× and 24.4×. Compiling the identifier regex once reduced validation allocation by 1008 bytes/op and median latency in both runs. High validation outliers limit mean claims. Feature extraction and statistics were slower in the first series and faster in the second. No reliable improvement is established for either. Statistics bytecode was identical. Background load, JIT and clock variability were uncontrolled.

The existing renderer runOfflineBenchmarks harness also ran with a redirected output path to preserve earlier reports. See hot.csv for 15 kernels, five warm-up and ten measured rounds with its own operation scaling. Heap deltas are approximate. Examples include config access 7.82 ns, adaptive observation 108 ns, particle provider hit 9.95 ns, entity scale 1.72 ns and compact vertex decode 1.94 ns. These isolated kernels cannot price mesh scheduling, shader overhead, driver stalls or end-to-end rendering. Those paths were left unchanged absent comparable evidence. No Minecraft FPS improvement is inferred.
