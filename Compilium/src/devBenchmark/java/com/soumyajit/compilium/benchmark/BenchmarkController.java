package com.soumyajit.compilium.benchmark;

import com.soumyajit.compilium.Compilium;
import com.soumyajit.compilium.client.CompiliumClient;
import com.soumyajit.compilium.diagnostics.FrameTimeRecorder;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Development-only, fixed-window measurement. It never sends commands or changes a normal world. */
public final class BenchmarkController {
    private final FrameTimeRecorder frames = new FrameTimeRecorder(16_384);
    private int worldTicks;
    private int measurementEndTick;
    private boolean readyLogged, measuring, measurementEndRequested, written;
    private BenchmarkMotionGuard motionGuard;

    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!BenchmarkSettings.ENABLED || event.phase != TickEvent.Phase.END || written) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return;
        if (BenchmarkSettings.REQUIRE_INTEGRATED_SERVER && minecraft.getSingleplayerServer() == null) return;
        worldTicks++;
        if (!readyLogged) {
            readyLogged = true;
            ResourceKey<Level> dimension = minecraft.level.dimension();
            Compilium.LOGGER.info("Compilium benchmark world ready: {} (integratedServer={}, expectedWorldFolder={})",
                dimension.location(), minecraft.getSingleplayerServer() != null,
                BenchmarkSettings.WORLD_FOLDER.isBlank() ? "unspecified" : BenchmarkSettings.WORLD_FOLDER);
        }
        if (!measuring && worldTicks >= BenchmarkSettings.WINDOW.warmupTicks()) {
            measuring = true;
            measurementEndTick = worldTicks + BenchmarkSettings.WINDOW.measurementTicks();
            motionGuard = BenchmarkMotionGuard.capture(minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(),
                minecraft.player.getYRot(), minecraft.player.getXRot());
            frames.recordNanos(System.nanoTime());
            Compilium.LOGGER.info("Compilium benchmark measurement started after {} warm-up ticks.", worldTicks);
        }
        if (measuring && worldTicks >= measurementEndTick) measurementEndRequested = true;
    }

    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (measuring && !written && event.phase == TickEvent.Phase.END) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null && motionGuard != null) {
                motionGuard.observe(minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(),
                    minecraft.player.getYRot(), minecraft.player.getXRot());
            }
            frames.recordFrame();
            // Finish on the render thread after the final tick, so the closing frame is sampled.
            if (measurementEndRequested) {
                if (minecraft.level != null) {
                    write(minecraft, minecraft.level.dimension().location().toString());
                    // A completed trial must end without menu input, otherwise later
                    // interleaved A/B trials cannot start from the same clean path.
                    minecraft.stop();
                }
            }
        }
    }

    private void write(Minecraft minecraft, String dimension) {
        written = true;
        double[] samples = frames.snapshot();
        if (samples.length == 0) { Compilium.LOGGER.error("Compilium benchmark produced no render samples."); return; }
        FrameTimeStatistics.Summary s = FrameTimeStatistics.summarize(samples, samples.length);
        List<String> activeModuleIds = CompiliumClient.activeModuleIds().stream().sorted().toList();
        List<String> modIds = new ArrayList<>();
        ModList.get().getMods().forEach(mod -> modIds.add(mod.getModId()));
        modIds.sort(Comparator.naturalOrder());
        String json = new StringBuilder(768)
            .append("{\n")
            .append("  \"timestamp\": \"").append(Instant.now()).append("\",\n")
            .append("  \"compiliumVersion\": \"1.0.0\",\n")
            .append("  \"compiliumOptimizationsEnabled\": ").append(BenchmarkSettings.OPTIMIZATIONS_ENABLED).append(",\n")
            .append("  \"scenario\": \"").append(esc(BenchmarkSettings.SCENARIO)).append("\",\n")
            .append("  \"expectedWorldFolder\": \"").append(esc(BenchmarkSettings.WORLD_FOLDER)).append("\",\n")
            .append("  \"integratedServerRequired\": ").append(BenchmarkSettings.REQUIRE_INTEGRATED_SERVER).append(",\n")
            .append("  \"integratedServerPresent\": ").append(minecraft.getSingleplayerServer() != null).append(",\n")
            .append("  \"dimension\": \"").append(esc(dimension)).append("\",\n")
            .append("  \"javaVersion\": \"").append(esc(System.getProperty("java.version"))).append("\",\n")
            .append("  \"forgeVersion\": \"47.4.22\",\n")
            .append("  \"embeddiumLoaded\": ").append(ModList.get().isLoaded("embeddium")).append(",\n")
            .append("  \"activeModules\": ").append(jsonArray(activeModuleIds)).append(",\n")
            .append("  \"installedModCount\": ").append(modIds.size()).append(",\n")
            .append("  \"installedModsSha256\": \"").append(sha256(String.join("\n", modIds))).append("\",\n")
            .append("  \"resolution\": \"").append(minecraft.getWindow().getWidth()).append('x').append(minecraft.getWindow().getHeight()).append("\",\n")
            .append("  \"renderDistanceChunks\": ").append(minecraft.options.renderDistance().get()).append(",\n")
            .append("  \"simulationDistanceChunks\": ").append(minecraft.options.simulationDistance().get()).append(",\n")
            .append("  \"graphicsMode\": \"").append(esc(minecraft.options.graphicsMode().get().name())).append("\",\n")
            .append("  \"fov\": ").append(minecraft.options.fov().get()).append(",\n")
            .append("  \"cameraStart\": ").append(motionGuard == null ? "null" : motionGuard.startJson()).append(",\n")
            .append("  \"cameraMoved\": ").append(motionGuard != null && motionGuard.moved()).append(",\n")
            .append("  \"maxCameraPositionDrift\": ").append(motionGuard == null ? 0.0D : motionGuard.maxPositionDrift()).append(",\n")
            .append("  \"maxCameraRotationDrift\": ").append(motionGuard == null ? 0.0F : motionGuard.maxRotationDrift()).append(",\n")
            .append("  \"validTrial\": ").append(motionGuard == null || !motionGuard.moved()).append(",\n")
            .append("  \"warmupTicks\": ").append(BenchmarkSettings.WINDOW.warmupTicks()).append(",\n")
            .append("  \"measurementTicks\": ").append(BenchmarkSettings.WINDOW.measurementTicks()).append(",\n")
            .append("  \"frameCount\": ").append(samples.length).append(",\n")
            .append("  \"meanFrameMs\": ").append(s.meanMs()).append(",\n")
            .append("  \"medianFrameMs\": ").append(s.medianMs()).append(",\n")
            .append("  \"p95FrameMs\": ").append(s.p95Ms()).append(",\n")
            .append("  \"p99FrameMs\": ").append(s.p99Ms()).append(",\n")
            .append("  \"worstFrameMs\": ").append(s.worstMs()).append(",\n")
            .append("  \"medianFps\": ").append(fps(s.medianMs())).append(",\n")
            .append("  \"onePercentLowFps\": ").append(fps(s.p99Ms())).append(",\n")
            .append("  \"pointOnePercentLowFps\": ").append(fps(s.worstMs())).append(",\n")
            .append("  \"allocationRateBytesPerSecond\": null,\n")
            .append("  \"gcPauseMs\": null\n")
            .append('}').toString();
        try {
            Path directory = Path.of(System.getProperty("compilium.benchmark.resultsDir", "run/compilium-benchmarks/results"));
            Files.createDirectories(directory);
            Path output = directory.resolve(System.currentTimeMillis() + "-mixed-" + (BenchmarkSettings.OPTIMIZATIONS_ENABLED ? "B" : "A") + ".json");
            Files.writeString(output, json, StandardCharsets.UTF_8);
            Compilium.LOGGER.info("Compilium benchmark complete: {} frames, median {} ms, p95 {} ms; {}", samples.length, s.medianMs(), s.p95Ms(), output);
        } catch (IOException e) { Compilium.LOGGER.error("Could not write Compilium benchmark result", e); }
    }
    private static String esc(String value) { return value.replace("\\", "\\\\").replace("\"", "\\\""); }
    private static String jsonArray(List<String> values) { return values.stream().map(value -> "\"" + esc(value) + "\"").collect(java.util.stream.Collectors.joining(", ", "[", "]")); }
    private static double fps(double frameMs) { return frameMs <= 0.0 ? 0.0 : 1000.0 / frameMs; }
    private static String sha256(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte aByte : bytes) hex.append(String.format("%02x", aByte));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException("JRE lacks SHA-256", e); }
    }
}
