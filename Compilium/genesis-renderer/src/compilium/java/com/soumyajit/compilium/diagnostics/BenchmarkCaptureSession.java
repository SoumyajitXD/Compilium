package com.soumyajit.compilium.diagnostics;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Bounded, zero-allocation-per-frame benchmark capture session with explicit
 * warm-up exclusion, configurable duration, CSV frame-time export, and JSON summary.
 * Never performs file I/O on the render thread during recording.
 */
public final class BenchmarkCaptureSession {
    public static final int DEFAULT_MAX_SAMPLES = 60_000;

    public enum State {
        IDLE,
        WARMING_UP,
        RECORDING,
        COMPLETED
    }

    public record CaptureMetadata(
            String compiliumVersion,
            String profile,
            int targetFps,
            boolean adaptiveEnabled,
            String caieState,
            List<String> activeActions,
            Map<String, Boolean> coreOptimizations,
            String cpuModel,
            int availableProcessors,
            String gpuRenderer,
            String glVersion,
            String osName,
            String javaVersion,
            String shaderState,
            double gpuEmaMs
    ) {
        public CaptureMetadata(
                String compiliumVersion,
                String profile,
                int targetFps,
                boolean adaptiveEnabled,
                String caieState,
                List<String> activeActions,
                Map<String, Boolean> coreOptimizations,
                String cpuModel,
                int availableProcessors,
                String gpuRenderer,
                String glVersion,
                String osName,
                String javaVersion
        ) {
            this(compiliumVersion, profile, targetFps, adaptiveEnabled, caieState, activeActions,
                    coreOptimizations, cpuModel, availableProcessors, gpuRenderer, glVersion, osName, javaVersion,
                    "UNKNOWN", Double.NaN);
        }
    }

    public record ExportResult(
            Path csvPath,
            Path jsonPath,
            FrameTimeStatistics.ExtendedSummary summary,
            int warmupExcludedFrames
    ) { }

    private final double[] buffer;
    private volatile State state = State.IDLE;
    private long warmupNanos;
    private long durationNanos;
    private long startNanos;
    private long recordingStartNanos;
    private long stopNanos;
    private Instant startedAt;
    private Instant stoppedAt;
    private int warmupExcluded;
    private int count;
    private int droppedSamples;
    private boolean truncated;
    private boolean worldTransitioned;
    private boolean cancelled;

    public BenchmarkCaptureSession() {
        this(DEFAULT_MAX_SAMPLES);
    }

    public BenchmarkCaptureSession(int maxSamples) {
        if (maxSamples < 16) {
            throw new IllegalArgumentException("maxSamples must be >= 16");
        }
        this.buffer = new double[maxSamples];
    }

    public synchronized void start(int durationSeconds, int warmupSeconds, long nowNanos) {
        if (durationSeconds <= 0) {
            throw new IllegalArgumentException("durationSeconds must be > 0");
        }
        if (warmupSeconds < 0) {
            throw new IllegalArgumentException("warmupSeconds must be >= 0");
        }
        this.warmupNanos = warmupSeconds * 1_000_000_000L;
        this.durationNanos = durationSeconds * 1_000_000_000L;
        this.startNanos = nowNanos;
        this.recordingStartNanos = nowNanos + this.warmupNanos;
        this.stopNanos = 0L;
        this.startedAt = Instant.now();
        this.stoppedAt = null;
        this.warmupExcluded = 0;
        this.count = 0;
        this.droppedSamples = 0;
        this.truncated = false;
        this.worldTransitioned = false;
        this.cancelled = false;
        this.state = warmupSeconds > 0 ? State.WARMING_UP : State.RECORDING;
    }

    public synchronized void stop(long nowNanos) {
        if (state == State.WARMING_UP || state == State.RECORDING) {
            this.stopNanos = nowNanos;
            this.stoppedAt = Instant.now();
            this.state = State.COMPLETED;
        }
    }

    public synchronized void cancel() {
        this.state = State.IDLE;
        this.count = 0;
        this.warmupExcluded = 0;
        this.droppedSamples = 0;
        this.truncated = false;
        this.worldTransitioned = false;
        this.cancelled = true;
    }

    public synchronized void onWorldTransition(long nowNanos) {
        if (state == State.WARMING_UP || state == State.RECORDING) {
            this.worldTransitioned = true;
            stop(nowNanos);
        }
    }

    public synchronized void reset() {
        this.state = State.IDLE;
        this.warmupExcluded = 0;
        this.count = 0;
        this.droppedSamples = 0;
        this.truncated = false;
        this.worldTransitioned = false;
        this.cancelled = false;
        this.startedAt = null;
        this.stoppedAt = null;
    }

    /**
     * Render-thread fast path: zero allocations, zero file I/O.
     * Returns true if the sample was recorded into the measured buffer.
     */
    public synchronized boolean recordFrame(double intervalMs, long nowNanos) {
        if (state == State.IDLE || state == State.COMPLETED) {
            return false;
        }
        if (!Double.isFinite(intervalMs) || intervalMs <= 0.0D) {
            droppedSamples++;
            return false;
        }
        if (state == State.WARMING_UP) {
            if (nowNanos < recordingStartNanos) {
                warmupExcluded++;
                return false;
            }
            state = State.RECORDING;
        }
        if (nowNanos - recordingStartNanos >= durationNanos) {
            stop(nowNanos);
            return false;
        }
        if (count < buffer.length) {
            buffer[count++] = intervalMs;
            return true;
        } else {
            truncated = true;
            stop(nowNanos);
            return false;
        }
    }

    public synchronized State state() { return state; }
    public synchronized int sampleCount() { return count; }
    public synchronized int warmupExcludedFrames() { return warmupExcluded; }
    public synchronized int droppedSamples() { return droppedSamples; }
    public synchronized boolean isTruncated() { return truncated; }
    public synchronized boolean isWorldTransitioned() { return worldTransitioned; }
    public synchronized boolean isCancelled() { return cancelled; }
    public synchronized boolean isValidCapture() { return count >= 100 && !truncated && !worldTransitioned && !cancelled; }
    public synchronized String validityReason() {
        if (cancelled) return "cancelled";
        if (worldTransitioned) return "world transition interrupted capture";
        if (truncated) return "sample buffer capacity reached";
        if (count < 100) return "insufficient samples (<100)";
        return "valid";
    }
    public int capacity() { return buffer.length; }

    public synchronized ExportResult exportToDirectory(Path dir, String prefix, CaptureMetadata meta) throws IOException {
        Objects.requireNonNull(dir, "dir");
        Objects.requireNonNull(meta, "meta");
        if (count == 0) {
            throw new IllegalStateException("No recorded samples to export");
        }
        Files.createDirectories(dir);
        String safePrefix = (prefix == null || prefix.isBlank()) ? "compilium-capture" : prefix.replaceAll("[^A-Za-z0-9_.-]", "_");
        long stamp = System.currentTimeMillis();
        Path csvPath = dir.resolve(safePrefix + "-" + stamp + ".csv");
        Path jsonPath = dir.resolve(safePrefix + "-" + stamp + ".json");

        double[] copy = new double[count];
        System.arraycopy(buffer, 0, copy, 0, count);
        FrameTimeStatistics.ExtendedSummary summary = FrameTimeStatistics.summarizeExtended(copy, count);

        try (BufferedWriter w = Files.newBufferedWriter(csvPath, StandardCharsets.UTF_8)) {
            w.write("frame_index,interval_ms\n");
            for (int i = 0; i < copy.length; i++) {
                w.write(Integer.toString(i));
                w.write(',');
                w.write(String.format(Locale.ROOT, "%.4f", copy[i]));
                w.write('\n');
            }
        }

        String json = buildJson(summary, meta);
        Files.writeString(jsonPath, json, StandardCharsets.UTF_8);
        return new ExportResult(csvPath, jsonPath, summary, warmupExcluded);
    }

    private String buildJson(FrameTimeStatistics.ExtendedSummary ext, CaptureMetadata meta) {
        FrameTimeStatistics.Summary s = ext.base();
        StringBuilder sb = new StringBuilder(1024);
        sb.append("{\n");
        sb.append("  \"compiliumVersion\": \"").append(esc(meta.compiliumVersion())).append("\",\n");
        sb.append("  \"startedAt\": \"").append(startedAt != null ? startedAt.toString() : "").append("\",\n");
        sb.append("  \"stoppedAt\": \"").append(stoppedAt != null ? stoppedAt.toString() : "").append("\",\n");
        sb.append("  \"warmupExcludedFrames\": ").append(warmupExcluded).append(",\n");
        sb.append("  \"droppedSamples\": ").append(droppedSamples).append(",\n");
        sb.append("  \"truncated\": ").append(truncated).append(",\n");
        sb.append("  \"worldTransitioned\": ").append(worldTransitioned).append(",\n");
        sb.append("  \"validCapture\": ").append(isValidCapture()).append(",\n");
        sb.append("  \"validityReason\": \"").append(esc(validityReason())).append("\",\n");
        sb.append("  \"sampleCount\": ").append(s.sampleCount()).append(",\n");
        sb.append("  \"totalDurationMs\": ").append(fmt(ext.totalDurationMs())).append(",\n");
        sb.append("  \"averageFps\": ").append(fmt(s.averageFps())).append(",\n");
        sb.append("  \"minFps\": ").append(fmt(s.worstMs() > 0 ? 1000.0 / s.worstMs() : Double.NaN)).append(",\n");
        sb.append("  \"onePercentLowFps\": ").append(fmt(s.onePercentLowFps())).append(",\n");
        sb.append("  \"pointOnePercentLowFps\": ").append(fmt(s.pointOnePercentLowFps())).append(",\n");
        sb.append("  \"meanMs\": ").append(fmt(s.meanMs())).append(",\n");
        sb.append("  \"medianMs\": ").append(fmt(s.medianMs())).append(",\n");
        sb.append("  \"p95Ms\": ").append(fmt(s.p95Ms())).append(",\n");
        sb.append("  \"p99Ms\": ").append(fmt(s.p99Ms())).append(",\n");
        sb.append("  \"worstMs\": ").append(fmt(s.worstMs())).append(",\n");
        sb.append("  \"framesOver16Ms\": ").append(ext.framesOver16Ms()).append(",\n");
        sb.append("  \"framesOver33Ms\": ").append(ext.framesOver33Ms()).append(",\n");
        sb.append("  \"framesOver50Ms\": ").append(ext.framesOver50Ms()).append(",\n");
        sb.append("  \"framesOver100Ms\": ").append(ext.framesOver100Ms()).append(",\n");
        sb.append("  \"stutterCount\": ").append(ext.stutterCount()).append(",\n");
        sb.append("  \"stutterFrequencyPct\": ").append(fmt(ext.stutterFrequencyPct())).append(",\n");
        sb.append("  \"shaderState\": \"").append(esc(meta.shaderState())).append("\",\n");
        sb.append("  \"gpuEmaMs\": ").append(fmt(meta.gpuEmaMs())).append(",\n");
        sb.append("  \"settings\": {\n");
        sb.append("    \"profile\": \"").append(esc(meta.profile())).append("\",\n");
        sb.append("    \"targetFps\": ").append(meta.targetFps()).append(",\n");
        sb.append("    \"adaptiveEnabled\": ").append(meta.adaptiveEnabled()).append("\n");
        sb.append("  },\n");
        sb.append("  \"caie\": {\n");
        sb.append("    \"state\": \"").append(esc(meta.caieState())).append("\",\n");
        sb.append("    \"activeActions\": [");
        List<String> actions = meta.activeActions() == null ? List.of() : meta.activeActions();
        for (int i = 0; i < actions.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append('"').append(esc(actions.get(i))).append('"');
        }
        sb.append("]\n  },\n");
        sb.append("  \"coreOptimizations\": {");
        if (meta.coreOptimizations() != null && !meta.coreOptimizations().isEmpty()) {
            sb.append('\n');
            int i = 0;
            for (var e : meta.coreOptimizations().entrySet()) {
                if (i++ > 0) sb.append(",\n");
                sb.append("    \"").append(esc(e.getKey())).append("\": ").append(e.getValue());
            }
            sb.append('\n').append("  ");
        }
        sb.append("},\n");
        sb.append("  \"hardware\": {\n");
        sb.append("    \"cpu\": \"").append(esc(meta.cpuModel())).append("\",\n");
        sb.append("    \"processors\": ").append(meta.availableProcessors()).append(",\n");
        sb.append("    \"gpuRenderer\": \"").append(esc(meta.gpuRenderer())).append("\",\n");
        sb.append("    \"glVersion\": \"").append(esc(meta.glVersion())).append("\",\n");
        sb.append("    \"os\": \"").append(esc(meta.osName())).append("\",\n");
        sb.append("    \"javaVersion\": \"").append(esc(meta.javaVersion())).append("\"\n");
        sb.append("  }\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static String fmt(double v) {
        return Double.isFinite(v) ? String.format(Locale.ROOT, "%.4f", v) : "null";
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }
}
