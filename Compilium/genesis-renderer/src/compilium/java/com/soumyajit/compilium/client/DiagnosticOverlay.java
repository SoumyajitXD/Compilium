package com.soumyajit.compilium.client;

import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.diagnostics.FrameTimeRecorder;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import com.soumyajit.compilium.diagnostics.PerformanceHudConfig;
import com.soumyajit.compilium.diagnostics.PerformanceHudFormatter;
import com.soumyajit.compilium.extras.DisplayOptions.HudTextGravity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;

import java.util.Locale;

/**
 * Compilium Performance HUD & Diagnostics Overlay.
 * <p>
 * Registered once via {@code RegisterGuiOverlaysEvent}. Reuses {@link CompiliumClient#frameTimes()}
 * and updates formatted text and summary statistics at the configured interval rather than per frame.
 */
public final class DiagnosticOverlay {
    private static final int MAX_SAMPLE_BUFFER = 8192;
    private static final int MAX_GRAPH_SAMPLES = 240;
    private static final int GRAPH_HEIGHT = 22;
    private static final int PADDING = 4;

    private static volatile boolean enabled;
    private static volatile boolean fpsHudEnabled;
    private static volatile boolean fullDiagnostics;
    private static volatile CompiliumConfigSnapshot activeSnap = CompiliumConfigSnapshot.defaults();

    private static long nextUpdateNanos;
    private static boolean forceUpdate = true;
    private static long lastSnapshotRevision = -1L;

    private static final double[] sampleBuffer = new double[MAX_SAMPLE_BUFFER];
    private static final double[] sortScratch = new double[MAX_SAMPLE_BUFFER];
    private static final double[] graphBuffer = new double[MAX_GRAPH_SAMPLES];
    private static int graphCount;
    private static double graphMaxMs = 36.0D;

    private static PerformanceHudFormatter.FormattedHud cachedHud = new PerformanceHudFormatter.FormattedHud(
            PerformanceHudConfig.Mode.DETAILED,
            new String[]{"-- FPS (awaiting samples)"},
            1,
            0xFFFFFF,
            false
    );
    private static String controllerLine = "";
    private static String particleLine = "";
    private static String overheadLine = "";

    private DiagnosticOverlay() { }

    public static void refresh() {
        refresh(CompiliumConfigService.effectiveOrDefaults());
    }

    public static void refresh(CompiliumConfigSnapshot snap) {
        activeSnap = snap;
        boolean full = snap.overlayEnabled() && snap.developmentDiagnostics();
        boolean fps = snap.fpsOverlayEnabled();
        boolean qol = snap.showCoordinates() || snap.showClock();
        fullDiagnostics = full;
        fpsHudEnabled = fps;
        enabled = full || fps || qol;
        if (snap.revision() != lastSnapshotRevision) {
            lastSnapshotRevision = snap.revision();
            forceUpdate = true;
        }
    }

    public static void disable() {
        enabled = false;
        fpsHudEnabled = false;
        fullDiagnostics = false;
        forceUpdate = true;
        graphCount = 0;
    }

    /** Forge 1.20.1 {@code RegisterGuiOverlaysEvent} callback. */
    public static void renderOverlay(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        if (!enabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.screen != null || mc.getOverlay() != null) {
            return;
        }
        CompiliumConfigSnapshot snap = activeSnap;
        if (snap.hudHideOnF3() && mc.options.renderDebug && !fullDiagnostics) {
            return;
        }
        if (snap.hudHideOnF1() && mc.options.hideGui) {
            return;
        }

        if (fpsHudEnabled || fullDiagnostics) {
            long now = System.nanoTime();
            long intervalNanos = Math.max(500, snap.hudUpdateIntervalMs()) * 1_000_000L;
            if (forceUpdate || now - nextUpdateNanos >= 0L) {
                updateCachedReadout(snap, CompiliumClient.frameTimes(), now, intervalNanos);
            }
            renderHudBox(g, mc.font, snap, cachedHud, graphBuffer, graphCount, graphMaxMs, screenWidth, screenHeight);
        }

        if (snap.showCoordinates() || snap.showClock()) {
            int qolY = snap.hudPosition().startsWith("TOP_") && fpsHudEnabled ? screenHeight - 24 : 6;
            if (snap.showCoordinates() && mc.player != null) {
                String coords = String.format(Locale.ROOT, "XYZ: %.1f / %.1f / %.1f",
                        mc.player.getX(), mc.player.getY(), mc.player.getZ());
                g.drawString(mc.font, coords, 6, qolY, 0xFFE8E8E8, true);
                qolY += 10;
            }
            if (snap.showClock() && mc.level != null) {
                long dayTime = mc.level.getDayTime();
                long day = dayTime / 24000L + 1L;
                int ticksInDay = (int) (dayTime % 24000L);
                int hour = ((ticksInDay / 1000) + 6) % 24;
                int minute = (int) (((ticksInDay % 1000) * 60L) / 1000L);
                String clock = String.format(Locale.ROOT, "Day %d | %02d:%02d", day, hour, minute);
                g.drawString(mc.font, clock, 6, qolY, 0xFFFFEEAA, true);
            }
        }

        if (fullDiagnostics) {
            int diagY = snap.hudPosition().startsWith("TOP_") ? screenHeight - 46 : 6;
            g.drawString(mc.font, controllerLine, 6, diagY, 0xFFFFFF, true);
            g.drawString(mc.font, particleLine, 6, diagY + 10, 0xFFFFFF, true);
            if (!overheadLine.isEmpty()) {
                g.drawString(mc.font, overheadLine, 6, diagY + 20, 0xD0E8FF, true);
            }
        }
    }

    /** Lightweight live preview rendered inside the Compilium settings screen. */
    public static void renderPreview(
            GuiGraphics g,
            Font font,
            CompiliumConfigSnapshot previewSnap,
            int screenWidth,
            int screenHeight
    ) {
        FrameTimeStatistics.Summary previewSummary = new FrameTimeStatistics.Summary(
                240, 11.4D, 87.7D, 82.4D, 12.1D, 11.8D, 15.2D, 18.6D, 21.0D, 22.4D, 56.2D, 47.6D);
        PerformanceHudFormatter.FormattedHud hud = PerformanceHudFormatter.format(
                previewSnap, previewSummary, 87.7D, "CAIE: MONITORING | q=0.00/0.60", "Core options: 4/8 configured");
        double[] previewGraph = new double[Math.min(60, previewSnap.hudGraphLength())];
        for (int i = 0; i < previewGraph.length; i++) {
            previewGraph[i] = (i % 19 == 0) ? 21.5D : (10.5D + (i % 5) * 0.7D);
        }
        renderHudBox(g, font, previewSnap, hud, previewGraph, previewGraph.length, 36.0D, screenWidth, screenHeight);
    }

    private static void updateCachedReadout(
            CompiliumConfigSnapshot snap,
            FrameTimeRecorder recorder,
            long now,
            long intervalNanos
    ) {
        PerformanceHudConfig.Mode hudMode = PerformanceHudConfig.Mode.parse(snap.hudMode());
        boolean minimalOnly = hudMode == PerformanceHudConfig.Mode.MINIMAL && !fullDiagnostics;

        int copied = 0;
        FrameTimeStatistics.Summary summary = null;
        if (!minimalOnly && recorder != null) {
            if (snap.hudUse15SecondWindow()) {
                copied = recorder.copyWithinSeconds(Math.max(1, snap.hudRollingWindowSeconds()), now, sampleBuffer);
            } else {
                int window = Math.max(2, Math.min(MAX_SAMPLE_BUFFER, snap.hudSampleWindowSize()));
                copied = recorder.copyRecent(window, sampleBuffer);
            }
            if (copied >= 2) {
                summary = FrameTimeStatistics.summarizeInto(
                        sampleBuffer,
                        copied,
                        sortScratch,
                        FrameTimeStatistics.DEFAULT_MIN_SAMPLES_1_PCT,
                        FrameTimeStatistics.DEFAULT_MIN_SAMPLES_01_PCT);
            }
        }

        int wantedGraph = Math.max(30, Math.min(MAX_GRAPH_SAMPLES, snap.hudGraphLength()));
        if (!minimalOnly && snap.hudGraphVisible() && copied > 0) {
            int gLen = Math.min(copied, wantedGraph);
            System.arraycopy(sampleBuffer, copied - gLen, graphBuffer, 0, gLen);
            graphCount = gLen;
            double maxInGraph = 0.0D;
            for (int i = 0; i < gLen; i++) {
                if (graphBuffer[i] > maxInGraph) maxInGraph = graphBuffer[i];
            }
            double targetScale = summary != null && Double.isFinite(summary.p99Ms())
                    ? Math.max(36.0D, Math.min(120.0D, summary.p99Ms() * 1.25D)) : 36.0D;
            graphMaxMs = Math.max(targetScale, Math.min(120.0D, maxInGraph));
        } else {
            graphCount = 0;
            graphMaxMs = 36.0D;
        }

        String adaptiveLine = "";
        String bottleneckLine = "";
        String optLine = "";
        if (hudMode == PerformanceHudConfig.Mode.ADVANCED) {
            if (snap.hudShowAdaptiveStatus()) {
                adaptiveLine = CompiliumClient.caieHudLine();
                bottleneckLine = CompiliumClient.bottleneckHudLine();
            }
            if (snap.hudShowOptimizations()) {
                optLine = CompiliumClient.coreOptionsSummary() + " | "
                        + com.soumyajit.compilium.mixin.UpstreamMixinPlugin.selectionSummary();
            }
        }
        String captureLine = CompiliumClient.isBenchmarkCaptureActive() ? CompiliumClient.benchmarkCaptureStatusLine() : "";

        double fps = recorder == null ? Double.NaN : recorder.windowedFps(now, 1_000_000_000L);
        String gpuLine = PerformanceHudFormatter.showsGpuMetric(snap) ? LwjglGpuTimerTelemetry.hudLine(now) : "";
        cachedHud = PerformanceHudFormatter.format(snap, summary, fps, adaptiveLine, optLine,
                gpuLine, bottleneckLine, captureLine,
                hudMode == PerformanceHudConfig.Mode.ADVANCED ? CompiliumClient.caieDiagnosticState() : null);

        if (fullDiagnostics) {
            controllerLine = String.join(" | ", CompiliumClient.activeModuleIds());
            CosmeticParticleSettings.Counts counts = CosmeticParticleSettings.counts();
            particleLine = "Ambient: " + (CosmeticParticleSettings.limiting() ? "budget " + CosmeticParticleSettings.effectiveBudget() : "unlimited")
                    + " | attempts " + counts.attempts() + " | admitted " + counts.admitted() + " | rejected " + counts.rejected();
            CompiliumClient.DiagnosticSnapshot diag = CompiliumClient.diagnosticSnapshot();
            if (diag.overhead() != null && diag.overhead().tickCount() > 0) {
                overheadLine = String.format(Locale.ROOT, "CAIE: %s | q=%.2f/%.2f | %s (%.0f%%) | %.1f us/tick",
                        diag.activeActions().isEmpty() ? "none" : String.join(",", diag.activeActions()),
                        diag.qualityBudgetUsed(), diag.maxQualityBudget(),
                        diag.forecastModel(), diag.forecastConfidence() * 100.0, diag.overhead().emaTickMicros());
            } else {
                overheadLine = "";
            }
        }
        forceUpdate = false;
        nextUpdateNanos = now + intervalNanos;
    }

    private static void renderHudBox(
            GuiGraphics g,
            Font font,
            CompiliumConfigSnapshot snap,
            PerformanceHudFormatter.FormattedHud hud,
            double[] graphData,
            int gCount,
            double maxMs,
            int screenWidth,
            int screenHeight
    ) {
        if (hud.lineCount() <= 0) return;
        int maxTextWidth = 0;
        for (int i = 0; i < hud.lineCount(); i++) {
            int w = font.width(hud.lines()[i]);
            if (w > maxTextWidth) maxTextWidth = w;
        }

        boolean drawGraph = hud.showGraph() && gCount >= 4;
        int graphWidth = drawGraph ? Math.max(maxTextWidth, Math.min(180, gCount)) : 0;
        int contentWidth = Math.max(maxTextWidth, graphWidth);
        int textHeight = hud.lineCount() * 10 - 1;
        int contentHeight = textHeight + (drawGraph ? 4 + GRAPH_HEIGHT : 0);
        int boxWidth = contentWidth + PADDING * 2;
        int boxHeight = contentHeight + PADDING * 2;

        float scale = (float) Math.max(0.50D, Math.min(2.00D, snap.hudScale()));
        PerformanceHudConfig.Position pos = PerformanceHudConfig.Position.parse(snap.hudPosition());
        HudTextGravity gravity = HudTextGravity.parse(snap.hudTextGravity());
        int marginX = Math.max(snap.hudOffsetX(), snap.hudTextMargin());
        int marginY = Math.max(snap.hudOffsetY(), snap.hudTextMargin());
        PerformanceHudConfig.Anchor anchor;
        if (gravity == HudTextGravity.CENTER) {
            int scaledW = Math.round(boxWidth * scale);
            int cx = Math.max(0, (screenWidth - scaledW) / 2);
            int cy = pos == PerformanceHudConfig.Position.BOTTOM_LEFT || pos == PerformanceHudConfig.Position.BOTTOM_RIGHT
                    ? Math.max(0, screenHeight - Math.round(boxHeight * scale) - marginY)
                    : marginY;
            anchor = new PerformanceHudConfig.Anchor(cx, cy);
        } else if (gravity == HudTextGravity.RIGHT && (pos == PerformanceHudConfig.Position.TOP_LEFT || pos == PerformanceHudConfig.Position.BOTTOM_LEFT)) {
            PerformanceHudConfig.Position rightPos = pos == PerformanceHudConfig.Position.BOTTOM_LEFT
                    ? PerformanceHudConfig.Position.BOTTOM_RIGHT
                    : PerformanceHudConfig.Position.TOP_RIGHT;
            anchor = PerformanceHudConfig.computeAnchor(
                    rightPos, screenWidth, screenHeight, boxWidth, boxHeight, scale, marginX, marginY);
        } else {
            anchor = PerformanceHudConfig.computeAnchor(
                    pos, screenWidth, screenHeight, boxWidth, boxHeight, scale, marginX, marginY);
        }

        int baseColor = 0xFF000000 | PerformanceHudConfig.parseRgb(snap.hudTextColor(), 0xFFFFFF);
        int fpsColor = 0xFF000000 | hud.primaryFpsRgb();
        boolean shadow = snap.hudTextShadow();
        boolean shadowBox = snap.hudTextShadowBox();

        var pose = g.pose();
        pose.pushPose();
        pose.translate(anchor.x(), anchor.y(), 0.0F);
        pose.scale(scale, scale, 1.0F);

        if (shadowBox) {
            g.fill(0, 0, boxWidth, boxHeight, 0x90505050);
        } else if (snap.hudBackgroundVisible() && snap.hudBackgroundOpacity() > 0.005D) {
            int bgColor = PerformanceHudConfig.withAlpha(0x0B0F14, snap.hudBackgroundOpacity());
            g.fill(0, 0, boxWidth, boxHeight, bgColor);
        }

        for (int i = 0; i < hud.lineCount(); i++) {
            int color = i == 0 ? fpsColor : baseColor;
            String line = hud.lines()[i];
            int lineW = font.width(line);
            int lineX = switch (gravity) {
                case LEFT -> PADDING;
                case CENTER -> PADDING + Math.max(0, (contentWidth - lineW) / 2);
                case RIGHT -> PADDING + Math.max(0, contentWidth - lineW);
            };
            g.drawString(font, line, lineX, PADDING + i * 10, color, shadow);
        }

        if (drawGraph) {
            renderFrameGraph(g, graphData, gCount, maxMs, PADDING, PADDING + textHeight + 4, contentWidth, GRAPH_HEIGHT);
        }

        pose.popPose();
    }

    private static void renderFrameGraph(
            GuiGraphics g,
            double[] data,
            int count,
            double maxMs,
            int x,
            int y,
            int width,
            int height
    ) {
        g.fill(x, y, x + width, y + height, 0x55000000);
        // Reference lines for 120 FPS (8.33 ms), 60 FPS (16.67 ms), and 30 FPS (33.33 ms).
        drawRefLine(g, x, y, width, height, 8.333D, maxMs, 0x4455FF99);
        drawRefLine(g, x, y, width, height, 16.667D, maxMs, 0x55FFDD55);
        drawRefLine(g, x, y, width, height, 33.333D, maxMs, 0x55FF6666);

        int bars = Math.min(count, width);
        int start = count - bars;
        int xOffset = x + (width - bars);
        for (int i = 0; i < bars; i++) {
            double ms = data[start + i];
            int h = Math.max(1, Math.min(height, (int) Math.round((ms / maxMs) * height)));
            int color = ms > 33.333D ? 0xFFFF5555 : (ms > 16.667D ? 0xFFFFBB44 : 0xFF55EE88);
            g.fill(xOffset + i, y + height - h, xOffset + i + 1, y + height, color);
        }
    }

    private static void drawRefLine(GuiGraphics g, int x, int y, int width, int height, double refMs, double maxMs, int color) {
        if (refMs >= maxMs) return;
        int lineY = y + height - Math.max(1, Math.min(height - 1, (int) Math.round((refMs / maxMs) * height)));
        g.fill(x, lineY, x + width, lineY + 1, color);
    }
}
