package io.compilium.benchmarkrecorder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One explicitly enabled, fail-closed recording per client process. */
final class NeutralRecorderSession {
    private static final Logger LOGGER = LoggerFactory.getLogger("NeutralBenchmarkRecorder");
    static final NeutralRecorderSession INSTANCE = new NeutralRecorderSession();
    static final int SETTLE_TICKS = 600;
    static final int MEASUREMENT_TICKS = 1200;

    private final int settleTicks;
    private final int measurementTicks;
    private final boolean exitOnComplete;
    private final float yawStep;
    private final List<RouteLeg> routeLegs;
    private final String mode;

    private int ticks = -1;
    private int postEndWaitTicks;
    private boolean measurementEndRequested;
    private boolean guiOpened;
    private boolean written;
    private Object world;
    private String invalidReason;
    private String lastWaitingScreen;
    private final List<Long> frameNanos = new ArrayList<>(4096);
    private final MotionEvidence motion = new MotionEvidence();
    private String environmentJson;

    NeutralRecorderSession() {
        this(
            System.getProperty("neutral.benchmark.mode"),
            Integer.getInteger("neutral.benchmark.settleTicks", SETTLE_TICKS),
            Integer.getInteger("neutral.benchmark.measurementTicks", MEASUREMENT_TICKS),
            Boolean.parseBoolean(System.getProperty("neutral.benchmark.exitOnComplete", "true")),
            parseFloatProperty("neutral.benchmark.yawStep", 0.3F),
            parseRoute(System.getProperty("neutral.benchmark.route"))
        );
    }

    NeutralRecorderSession(String property) {
        this(property, SETTLE_TICKS, MEASUREMENT_TICKS, false, 0.3F, parseRoute(null));
    }

    NeutralRecorderSession(String property, int settleTicks, int measurementTicks, boolean exitOnComplete,
                           float yawStep, List<RouteLeg> routeLegs) {
        this.mode = modeFromProperty(property);
        if (settleTicks < 0) throw new IllegalArgumentException("settleTicks must be non-negative");
        if (measurementTicks < 1) throw new IllegalArgumentException("measurementTicks must be positive");
        this.settleTicks = settleTicks;
        this.measurementTicks = measurementTicks;
        this.exitOnComplete = exitOnComplete;
        this.yawStep = yawStep;
        this.routeLegs = routeLegs;
    }

    static String modeFromProperty(String value) {
        if (value == null || value.equals("off")) return "off";
        if (!value.equals("traversal") && !value.equals("stationary")
                && !value.equals("rotation") && !value.equals("gui")) {
            throw new IllegalArgumentException("neutral.benchmark.mode must be off, stationary, rotation, traversal or gui");
        }
        return value;
    }

    void tick() {
        if (mode.equals("off") || written) return;
        Minecraft minecraft = Minecraft.getInstance();
        observe(minecraft.level, minecraft.player != null, minecraft.isWindowActive(), minecraft.isPaused());
        if (invalidReason != null) {
            releaseControls(minecraft);
            finishAndMaybeStop(minecraft);
            return;
        }
        if (minecraft.level == null || minecraft.player == null) {
            String screenName = minecraft.screen == null ? "null" : minecraft.screen.getClass().getName();
            if (!screenName.equals(lastWaitingScreen)) {
                lastWaitingScreen = screenName;
                LOGGER.info("Waiting for world entry (screen={})", screenName);
                if (minecraft.screen instanceof net.minecraftforge.client.gui.LoadingErrorScreen errScreen) {
                    try {
                        for (String fieldName : new String[]{"modLoadErrors", "modLoadWarnings"}) {
                            var f = net.minecraftforge.client.gui.LoadingErrorScreen.class.getDeclaredField(fieldName);
                            f.setAccessible(true);
                            for (Object item : (List<?>) f.get(errScreen)) {
                                String msg = item instanceof net.minecraftforge.fml.ModLoadingWarning w
                                    ? w.formatToString()
                                    : (item instanceof net.minecraftforge.fml.ModLoadingException e ? e.formatToString() : item.toString());
                                LOGGER.error("LoadingError {}: {}", fieldName, msg);
                            }
                        }
                    } catch (Throwable t) {
                        LOGGER.error("Failed to inspect LoadingErrorScreen", t);
                    }
                }
            }
            return;
        }
        if (measurementEndRequested) {
            releaseControls(minecraft);
            postEndWaitTicks++;
            if (postEndWaitTicks >= 5) {
                finalizeComplete(minecraft);
            }
            return;
        }

        advanceClock();
        boolean measure = "MEASUREMENT".equals(phase());
        if (measure) {
            int measureTickIndex = ticks - settleTicks;
            applyScenarioTick(minecraft, measureTickIndex);
            motion.sample(minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(),
                minecraft.player.getYRot(), minecraft.player.getXRot());
        } else {
            releaseControls(minecraft);
        }

        if (ticks >= settleTicks + measurementTicks - 1 && measure) {
            measurementEndRequested = true;
            releaseControls(minecraft);
        } else if ("COMPLETE".equals(phase())) {
            finalizeComplete(minecraft);
        }
    }

    private void applyScenarioTick(Minecraft minecraft, int measureTickIndex) {
        if (mode.equals("traversal")) {
            RouteLeg leg = legForTick(measureTickIndex);
            minecraft.player.setYRot(leg.yaw);
            minecraft.player.setXRot(leg.pitch);
            minecraft.options.keyUp.setDown(true);
            minecraft.options.keySprint.setDown(leg.sprint);
        } else if (mode.equals("rotation")) {
            if (measureTickIndex == 0) {
                minecraft.player.setXRot(0.0F);
            }
            minecraft.player.setYRot(minecraft.player.getYRot() + yawStep);
        } else if (mode.equals("gui") && !guiOpened) {
            guiOpened = true;
            minecraft.setScreen(new InventoryScreen(minecraft.player));
        }
    }

    private RouteLeg legForTick(int measureTickIndex) {
        int elapsed = 0;
        for (RouteLeg leg : routeLegs) {
            if (measureTickIndex < elapsed + leg.ticks) {
                return leg;
            }
            elapsed += leg.ticks;
        }
        return routeLegs.get(routeLegs.size() - 1);
    }

    private void releaseControls(Minecraft minecraft) {
        minecraft.options.keyUp.setDown(false);
        minecraft.options.keySprint.setDown(false);
        if (guiOpened && minecraft.screen instanceof InventoryScreen) {
            minecraft.setScreen(null);
            guiOpened = false;
        }
    }

    void observe(Object currentWorld, boolean playerPresent, boolean focused, boolean paused) {
        if (invalidReason != null || mode.equals("off")) return;
        if (world == null) {
            if (currentWorld == null || !playerPresent) return;
            world = currentWorld;
        }
        if (currentWorld != world || !playerPresent) invalidReason = "world_transition";
        else if (!focused) invalidReason = "focus_lost";
        else if (paused) invalidReason = "paused";
    }

    void onFrame(long timestampNanos) {
        if (mode.equals("off") || written || invalidReason != null) return;
        if (!"MEASUREMENT".equals(phase())) return;
        Minecraft minecraft = Minecraft.getInstance();
        observe(minecraft.level, minecraft.player != null, minecraft.isWindowActive(), minecraft.isPaused());
        if (invalidReason != null) {
            releaseControls(minecraft);
            finishAndMaybeStop(minecraft);
            return;
        }
        recordFrame(timestampNanos);
        if (invalidReason != null) {
            releaseControls(minecraft);
            finishAndMaybeStop(minecraft);
            return;
        }
        if (measurementEndRequested) {
            finalizeComplete(minecraft);
        }
    }

    void onShutdown() {
        if (mode.equals("off") || written) return;
        if (invalidReason == null && !"COMPLETE".equals(phase())) {
            invalidReason = "aborted_before_complete";
        }
        writeResultSafely();
        written = true;
    }

    private void finalizeComplete(Minecraft minecraft) {
        if (ticks < settleTicks + measurementTicks) {
            ticks = settleTicks + measurementTicks;
        }
        if (frameNanos.size() < 2 && invalidReason == null) {
            invalidReason = "insufficient_frames";
        }
        environmentJson = captureEnvironment(minecraft);
        releaseControls(minecraft);
        finishAndMaybeStop(minecraft);
    }

    private void finishAndMaybeStop(Minecraft minecraft) {
        if (written) return;
        if (environmentJson == null && minecraft != null) {
            environmentJson = captureEnvironment(minecraft);
        }
        writeResultSafely();
        written = true;
        if (exitOnComplete && minecraft != null) {
            minecraft.stop();
        }
    }

    String phase() {
        if (ticks < 0) return "STARTUP_OR_WORLD_ENTRY";
        if (ticks < settleTicks) return "SETTLE";
        if (ticks < settleTicks + measurementTicks) return "MEASUREMENT";
        return "COMPLETE";
    }

    void advanceClock() { if (ticks < 0) ticks = 0; ticks++; }

    void recordFrame(long timestampNanos) {
        if (!"MEASUREMENT".equals(phase()) || invalidReason != null || mode.equals("off")) return;
        if (!frameNanos.isEmpty() && timestampNanos <= frameNanos.get(frameNanos.size() - 1)) {
            invalidReason = "non_increasing_timestamps";
            return;
        }
        frameNanos.add(timestampNanos);
    }

    List<Long> frames() { return List.copyOf(frameNanos); }
    String invalidReason() { return invalidReason; }

    String resultJson() {
        String reason = invalidReason != null ? invalidReason
            : !"COMPLETE".equals(phase()) ? "incomplete"
            : frameNanos.size() < 2 ? "insufficient_frames"
            : null;
        StringBuilder sb = new StringBuilder(1024);
        sb.append("{\n  \"recorderModId\": \"neutralbenchmarkrecorder\",\n")
          .append("  \"recorderVersion\": \"1.1.0\",\n")
          .append("  \"phase\": \"").append(phase()).append("\",\n")
          .append("  \"mode\": \"").append(mode).append("\",\n")
          .append("  \"settleTicks\": ").append(settleTicks).append(",\n")
          .append("  \"measurementTicks\": ").append(measurementTicks).append(",\n")
          .append("  \"sessionValid\": ").append(reason == null).append(",\n")
          .append("  \"invalidReason\": ").append(reason == null ? "null" : "\"" + reason + "\"").append(",\n")
          .append("  \"motionEvidence\": ").append(motion.json()).append(",\n");
        if (environmentJson != null) {
            sb.append("  \"environment\": ").append(environmentJson).append(",\n");
        }
        sb.append("  \"frameCount\": ").append(Math.max(0, frameNanos.size() - 1)).append(",\n")
          .append("  \"frameEndTimestampsNanos\": ").append(frameNanos);
        if (reason != null) {
            sb.append("\n}\n");
            return sb.toString();
        }
        List<Double> durations = new ArrayList<>(frameNanos.size() - 1);
        double totalMs = 0.0D;
        for (int i = 1; i < frameNanos.size(); i++) {
            double d = (frameNanos.get(i) - frameNanos.get(i - 1)) / 1_000_000.0D;
            durations.add(d);
            totalMs += d;
        }
        durations.sort(Comparator.naturalOrder());
        int n = durations.size();
        int slow1PctCount = Math.max(1, (int) Math.ceil(n * 0.01D));
        double slow1PctMs = sumLargest(durations, slow1PctCount);
        int slow01PctCount = Math.max(1, (int) Math.ceil(n * 0.001D));
        double slow01PctMs = sumLargest(durations, slow01PctCount);

        sb.append(",\n  \"averageFps\": ").append(totalMs > 0.0D ? (1000.0D * n / totalMs) : 0.0D)
          .append(",\n  \"onePercentLowFps\": ").append(slow1PctMs > 0.0D ? (1000.0D * slow1PctCount / slow1PctMs) : 0.0D)
          .append(",\n  \"pointOnePercentLowFps\": ").append(slow01PctMs > 0.0D ? (1000.0D * slow01PctCount / slow01PctMs) : 0.0D)
          .append(",\n  \"medianFrameMs\": ").append(percentile(durations, .50D))
          .append(",\n  \"p90FrameMs\": ").append(percentile(durations, .90D))
          .append(",\n  \"p95FrameMs\": ").append(percentile(durations, .95D))
          .append(",\n  \"p99FrameMs\": ").append(percentile(durations, .99D))
          .append(",\n  \"p999FrameMs\": ").append(n >= 1000 ? Double.toString(percentile(durations, .999D)) : "null")
          .append(",\n  \"worstFrameMs\": ").append(durations.get(n - 1))
          .append(",\n  \"longFramesOver33ms\": ").append(countAtLeast(durations, 33.333D))
          .append(",\n  \"longFramesOver50ms\": ").append(countAtLeast(durations, 50.0D))
          .append("\n}\n");
        return sb.toString();
    }

    void writeResult(Path directory) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(
            directory.resolve("neutral-" + System.currentTimeMillis() + "-" + UUID.randomUUID() + ".json"),
            resultJson(),
            StandardCharsets.UTF_8
        );
    }

    private void writeResultSafely() {
        try {
            writeResult(Path.of(System.getProperty("neutral.benchmark.resultsDir", "neutral-benchmark-results")));
        } catch (IOException exception) {
            LOGGER.error("Neutral recorder could not write result", exception);
        }
    }

    private static String captureEnvironment(Minecraft mc) {
        if (mc == null) return "null";
        String dimension = mc.level != null ? mc.level.dimension().location().toString() : "none";
        String resolution = mc.getWindow() != null ? mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight() : "unknown";
        int renderDist = mc.options != null ? mc.options.renderDistance().get() : -1;
        int simDist = mc.options != null ? mc.options.simulationDistance().get() : -1;
        boolean vsync = mc.options != null && mc.options.enableVsync().get();
        int maxFps = mc.options != null ? mc.options.framerateLimit().get() : -1;
        String graphics = mc.options != null ? mc.options.graphicsMode().get().name() : "unknown";
        double serverMspt = -1.0D;
        IntegratedServer server = mc.getSingleplayerServer();
        if (server != null && server.tickTimes != null && server.tickTimes.length > 0) {
            int count = Math.min(server.tickTimes.length, Math.max(1, server.getTickCount()));
            long sumNanos = 0L;
            for (int i = 0; i < count; i++) {
                sumNanos += server.tickTimes[i];
            }
            serverMspt = (sumNanos / (double) count) / 1_000_000.0D;
        }
        List<String> modIds = new ArrayList<>();
        try {
            ModList.get().getMods().forEach(info -> modIds.add(info.getModId()));
            modIds.sort(Comparator.naturalOrder());
        } catch (Throwable ignored) {
        }
        StringBuilder modsJson = new StringBuilder("[");
        for (int i = 0; i < modIds.size(); i++) {
            if (i > 0) modsJson.append(',');
            modsJson.append('"').append(esc(modIds.get(i))).append('"');
        }
        modsJson.append(']');
        return "{\"javaVersion\":\"" + esc(System.getProperty("java.version", "unknown"))
            + "\",\"dimension\":\"" + esc(dimension)
            + "\",\"resolution\":\"" + esc(resolution)
            + "\",\"renderDistanceChunks\":" + renderDist
            + ",\"simulationDistanceChunks\":" + simDist
            + ",\"vsync\":" + vsync
            + ",\"maxFps\":" + maxFps
            + ",\"graphicsMode\":\"" + esc(graphics)
            + "\",\"integratedServerMeanMspt\":" + (serverMspt >= 0.0D ? Double.toString(serverMspt) : "null")
            + ",\"loadedModCount\":" + modIds.size()
            + ",\"loadedModIds\":" + modsJson + "}";
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static double sumLargest(List<Double> sortedAsc, int count) {
        double sum = 0.0D;
        int start = sortedAsc.size() - count;
        for (int i = start; i < sortedAsc.size(); i++) {
            sum += sortedAsc.get(i);
        }
        return sum;
    }

    private static double percentile(List<Double> ordered, double value) {
        return ordered.get(Math.min(ordered.size() - 1, Math.max(0, (int) Math.ceil(ordered.size() * value) - 1)));
    }

    private static int countAtLeast(List<Double> values, double threshold) {
        int count = 0;
        for (double value : values) {
            if (value >= threshold) count++;
        }
        return count;
    }

    private static float parseFloatProperty(String key, float defaultVal) {
        String raw = System.getProperty(key);
        if (raw == null || raw.isBlank()) return defaultVal;
        return Float.parseFloat(raw.trim());
    }

    static List<RouteLeg> parseRoute(String spec) {
        if (spec == null || spec.isBlank()) {
            float yaw = parseFloatProperty("neutral.benchmark.yaw", 90.0F);
            float pitch = parseFloatProperty("neutral.benchmark.pitch", 0.0F);
            boolean sprint = Boolean.parseBoolean(System.getProperty("neutral.benchmark.sprint", "false"));
            return List.of(new RouteLeg(yaw, pitch, Integer.MAX_VALUE, sprint));
        }
        List<RouteLeg> legs = new ArrayList<>();
        for (String part : spec.split(";")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            String[] fields = trimmed.split(",");
            if (fields.length < 3 || fields.length > 4) {
                throw new IllegalArgumentException("Route leg must be yaw,pitch,ticks[,sprint]: " + trimmed);
            }
            float yaw = Float.parseFloat(fields[0].trim());
            float pitch = Float.parseFloat(fields[1].trim());
            int ticks = Integer.parseInt(fields[2].trim());
            boolean sprint = fields.length == 4 && Boolean.parseBoolean(fields[3].trim());
            legs.add(new RouteLeg(yaw, pitch, Math.max(1, ticks), sprint));
        }
        if (legs.isEmpty()) throw new IllegalArgumentException("Empty route spec");
        return List.copyOf(legs);
    }

    record RouteLeg(float yaw, float pitch, int ticks, boolean sprint) { }
}
