package com.soumyajit.compilium.benchmark;

import com.soumyajit.compilium.caie.AdaptiveEngine;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.diagnostics.FrameTimeRecorder;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import com.soumyajit.compilium.diagnostics.PerformanceHudFormatter;
import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.CosmeticParticleBudget;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import com.soumyajit.compilium.optimization.FontWidthCache;
import com.soumyajit.compilium.optimization.ParticleProviderOptimizer;
import com.soumyajit.compilium.optimization.ParticleRenderOptimizer;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex;
import org.compilium.diagnostics.TextureDiagnostics;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight, forked-JVM offline benchmark harness for Compilium production hot paths.
 * Reports mean ns/op, standard deviation, 95% confidence interval, and GC/allocation overhead.
 */
public final class OfflineBenchmarkHarness {
    private static final int WARMUP_ROUNDS = 5;
    private static final int MEASURE_ROUNDS = 10;
    private static final int OPS_PER_ROUND = 200_000;

    private record BenchResult(
            String name,
            double meanNsPerOp,
            double stddevNsPerOp,
            double ci95NsPerOp,
            long gcCountDelta,
            long gcTimeMsDelta,
            long approxAllocBytes
    ) { }

    @FunctionalInterface
    private interface BenchKernel {
        long run(int ops);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Output directory required");
        }
        Path outDir = Path.of(args[0]);
        Files.createDirectories(outDir);

        // Realistic fixtures
        FontWidthCache.setEnabled(true);
        FontWidthCache fontCache = new FontWidthCache();
        String[] sampleLabels = {
                "FPS: 60 | Target: 60", "Chunk: 12, 4, -8", "Entity: minecraft:zombie",
                "Biome: minecraft:plains", "Compilium Diagnostics", "Memory: 42% (512MB)"
        };
        for (String s : sampleLabels) {
            fontCache.put(s, s.length() * 6);
        }

        ParticleRenderOptimizer.setSkipEmptyBucketsEnabled(true);
        List<Object> emptyBucket = Collections.emptyList();
        CosmeticParticleBudget particleBudget = new CosmeticParticleBudget();

        EntityDistanceOptimizer.setFeatureEnabled(true);
        EntityDistanceOptimizer.setManualScale(0.85);
        BlockEntityDistanceOptimizer.setEnabled(true);
        BlockEntityDistanceOptimizer.setManualDistanceCap(64);
        AdaptiveEngine engine = new AdaptiveEngine();

        List<BenchResult> results = new ArrayList<>();

        results.add(measure("config_snapshot_access", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
                acc += snap.targetFps() + (snap.skipEmptyParticleBuckets() ? 1 : 0);
            }
            return acc;
        }));

        results.add(measure("font_width_cache_hit", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                acc += fontCache.get(sampleLabels[i % sampleLabels.length]);
            }
            return acc;
        }));

        results.add(measure("particle_skip_empty_bucket", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                if (ParticleRenderOptimizer.shouldSkipBucket(emptyBucket)) acc++;
            }
            return acc;
        }));

        results.add(measure("particle_cosmetic_budget", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                if ((i & 1023) == 0) particleBudget.reset();
                if (particleBudget.shouldSuppress(true, true, 128)) acc++;
            }
            return acc;
        }));

        results.add(measure("entity_distance_scale_eval", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                acc += Double.doubleToRawLongBits(EntityDistanceOptimizer.effectiveScale());
            }
            return acc;
        }));

        results.add(measure("block_entity_distance_check", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                if (BlockEntityDistanceOptimizer.isWithinDistance(100 + (i & 31), 64, 100, 0, 64, 0, 12)) {
                    acc++;
                }
            }
            return acc;
        }));

        results.add(measure("compact_vertex_decode", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                float p = CompactChunkVertex.decodePosition((short) (i & 0x7FFF));
                acc += Float.floatToRawIntBits(p);
            }
            return acc;
        }));

        results.add(measure("adaptive_engine_observe", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                engine.observeFrame(16.0 + (i & 7) * 0.1);
                acc += Double.doubleToRawLongBits(engine.predictedFrameMs());
            }
            return acc;
        }));

        results.add(measure("disabled_texture_diagnostics", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                TextureDiagnostics.captureIfRequested();
                acc += i;
            }
            return acc;
        }));

        // Dev.18 HUD & Optimization Benchmarks
        CompiliumConfigSnapshot hudDefaultSnap = CompiliumConfigSnapshot.defaults();
        results.add(measure("hud_disabled_overhead", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                if (CompiliumConfigService.effectiveOrDefaults().fpsOverlayEnabled()) acc++;
                acc += i & 1;
            }
            return acc;
        }));

        FrameTimeRecorder hudRecorder = new FrameTimeRecorder(1000);
        results.add(measure("hud_enabled_collection", ops -> {
            long acc = 0;
            long t = 1_000_000_000L;
            for (int i = 0; i < ops; i++) {
                t += 16_000_000L + ((i & 7) * 250_000L);
                acc += Double.doubleToRawLongBits(hudRecorder.recordNanos(t));
            }
            return acc;
        }));

        double[] hudSamples = new double[240];
        double[] hudScratch = new double[240];
        hudRecorder.copyRecent(240, hudSamples);
        results.add(measure("hud_stats_calculation", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                var s = FrameTimeStatistics.summarizeInto(hudSamples, 240, hudScratch, 20, 100);
                acc += Double.doubleToRawLongBits(s.onePercentLowFps());
            }
            return acc;
        }));

        FrameTimeStatistics.Summary hudSummary = FrameTimeStatistics.summarizeInto(hudSamples, 240, hudScratch, 20, 100);
        results.add(measure("hud_formatting_detailed", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                var f = PerformanceHudFormatter.format(hudDefaultSnap, hudSummary, "CAIE: INACTIVE", "Opts: 4/8 active");
                acc += f.lineCount();
            }
            return acc;
        }));

        double[] graphBuf = new double[90];
        results.add(measure("hud_graph_data_prep", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                int g = hudRecorder.copyRecent(90, graphBuf);
                double max = 0.0;
                for (int j = 0; j < g; j++) {
                    if (graphBuf[j] > max) max = graphBuf[j];
                }
                acc += Double.doubleToRawLongBits(max);
            }
            return acc;
        }));

        ParticleProviderOptimizer.setEnabled(true);
        ParticleProviderOptimizer<String, String> providerCache = new ParticleProviderOptimizer<>();
        String[] pTypes = {"minecraft:smoke", "minecraft:flame", "minecraft:rain", "minecraft:portal"};
        for (String pt : pTypes) providerCache.putFast(pt, pt + "_provider");
        results.add(measure("particle_provider_cache_hit", ops -> {
            long acc = 0;
            for (int i = 0; i < ops; i++) {
                Object p = providerCache.getFast(pTypes[i & 3]);
                if (p != null) acc++;
            }
            return acc;
        }));

        writeOutputs(outDir, results);
    }

    private static BenchResult measure(String name, BenchKernel kernel) {
        long sink = 0;
        for (int w = 0; w < WARMUP_ROUNDS; w++) {
            sink ^= kernel.run(OPS_PER_ROUND / 2);
        }

        System.gc();
        long gcCountBefore = totalGcCount();
        long gcTimeBefore = totalGcTimeMs();
        long usedBefore = usedHeap();

        double[] samples = new double[MEASURE_ROUNDS];
        for (int r = 0; r < MEASURE_ROUNDS; r++) {
            long t0 = System.nanoTime();
            sink ^= kernel.run(OPS_PER_ROUND);
            long t1 = System.nanoTime();
            samples[r] = (double) (t1 - t0) / OPS_PER_ROUND;
        }
        if (sink == 42L) {
            System.out.print("");
        }

        long usedAfter = usedHeap();
        long gcCountAfter = totalGcCount();
        long gcTimeAfter = totalGcTimeMs();

        double sum = 0.0;
        for (double s : samples) sum += s;
        double mean = sum / MEASURE_ROUNDS;
        double var = 0.0;
        for (double s : samples) var += (s - mean) * (s - mean);
        double stddev = Math.sqrt(var / Math.max(1, MEASURE_ROUNDS - 1));
        double ci95 = 1.96 * stddev / Math.sqrt(MEASURE_ROUNDS);

        return new BenchResult(
                name, mean, stddev, ci95,
                Math.max(0, gcCountAfter - gcCountBefore),
                Math.max(0, gcTimeAfter - gcTimeBefore),
                Math.max(0L, usedAfter - usedBefore)
        );
    }

    private static long totalGcCount() {
        long total = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = gc.getCollectionCount();
            if (c > 0) total += c;
        }
        return total;
    }

    private static long totalGcTimeMs() {
        long total = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long t = gc.getCollectionTime();
            if (t > 0) total += t;
        }
        return total;
    }

    private static long usedHeap() {
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    private static void writeOutputs(Path outDir, List<BenchResult> results) throws Exception {
        StringBuilder csv = new StringBuilder();
        csv.append("benchmark,mean_ns_per_op,stddev_ns,ci95_ns,gc_count,gc_time_ms,approx_heap_delta_bytes\n");
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"javaVersion\": \"").append(System.getProperty("java.version")).append("\",\n");
        json.append("  \"os\": \"").append(System.getProperty("os.name")).append("\",\n");
        json.append("  \"warmupRounds\": ").append(WARMUP_ROUNDS).append(",\n");
        json.append("  \"measureRounds\": ").append(MEASURE_ROUNDS).append(",\n");
        json.append("  \"opsPerRound\": ").append(OPS_PER_ROUND).append(",\n");
        json.append("  \"benchmarks\": [\n");
        for (int i = 0; i < results.size(); i++) {
            BenchResult r = results.get(i);
            csv.append(String.format(Locale.ROOT, "%s,%.4f,%.4f,%.4f,%d,%d,%d%n",
                    r.name(), r.meanNsPerOp(), r.stddevNsPerOp(), r.ci95NsPerOp(),
                    r.gcCountDelta(), r.gcTimeMsDelta(), r.approxAllocBytes()));
            json.append(String.format(Locale.ROOT,
                    "    {\"name\": \"%s\", \"meanNsPerOp\": %.4f, \"stddevNs\": %.4f, \"ci95Ns\": %.4f, \"gcCount\": %d, \"gcTimeMs\": %d, \"approxHeapDeltaBytes\": %d}%s%n",
                    r.name(), r.meanNsPerOp(), r.stddevNsPerOp(), r.ci95NsPerOp(),
                    r.gcCountDelta(), r.gcTimeMsDelta(), r.approxAllocBytes(),
                    i + 1 < results.size() ? "," : ""));
            System.out.printf(Locale.ROOT, "%-32s mean=%8.3f ns/op  ±%.3f (95%% CI)  gc=%d (%dms)  heapDelta=%d B%n",
                    r.name(), r.meanNsPerOp(), r.ci95NsPerOp(), r.gcCountDelta(), r.gcTimeMsDelta(), r.approxAllocBytes());
        }
        json.append("  ]\n}\n");
        Files.writeString(outDir.resolve("benchmark-results.csv"), csv.toString(), StandardCharsets.UTF_8);
        Files.writeString(outDir.resolve("benchmark-results.json"), json.toString(), StandardCharsets.UTF_8);
    }
}
