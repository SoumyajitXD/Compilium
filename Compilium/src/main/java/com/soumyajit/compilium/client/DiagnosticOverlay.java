package com.soumyajit.compilium.client;

import com.soumyajit.compilium.config.CompiliumConfig;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;

import java.util.Locale;

/** Updates formatted text at most once a second, on the client render thread. */
public final class DiagnosticOverlay {
    private static volatile boolean enabled;
    private static long nextUpdate;
    private static String line = "Compilium: awaiting frame samples";
    private static String controllerLine = "";
    private static String particleLine = "";
    private static String overheadLine = "";
    private static double[] graphSamples = new double[0];

    private DiagnosticOverlay() { }

    public static void refresh() {
        enabled = CompiliumConfig.OVERLAY_ENABLED.get() && CompiliumConfig.DEVELOPMENT_DIAGNOSTICS.get();
    }

    public static void disable() {
        enabled = false;
        nextUpdate = 0;
    }

    public static void onOverlay(RenderGuiOverlayEvent.Post event) {
        if (!enabled || !event.getOverlay().id().equals(VanillaGuiOverlay.HOTBAR.id())) return;
        long now = System.nanoTime();
        if (now - nextUpdate >= 0) {
            double[] data = CompiliumClient.frameTimes().snapshot();
            graphSamples = data;
            if (data.length >= 2) {
                FrameTimeStatistics.Summary s = FrameTimeStatistics.summarize(data, data.length);
                line = String.format(Locale.ROOT, "Compilium: %.1f FPS | mean %.1f ms | P95 %.1f | P99 %.1f",
                        1000.0 / s.meanMs(), s.meanMs(), s.p95Ms(), s.p99Ms());
            } else {
                line = "Compilium: awaiting frame samples";
            }
            controllerLine = String.join(" | ", CompiliumClient.activeModuleIds());
            CosmeticParticleSettings.Counts counts = CosmeticParticleSettings.counts();
            particleLine = "Ambient: " + (CosmeticParticleSettings.limiting() ? "budget " + CosmeticParticleSettings.effectiveBudget() : "unlimited")
                    + " | attempts " + counts.attempts() + " | admitted " + counts.admitted() + " | rejected " + counts.rejected();
            CompiliumClient.DiagnosticSnapshot snap = CompiliumClient.diagnosticSnapshot();
            if (snap.overhead() != null && snap.overhead().tickCount() > 0) {
                overheadLine = String.format(Locale.ROOT, "CAIE: %s | q=%.2f/%.2f | %s (%.0f%%) | %.1f us/tick",
                        snap.activeActions().isEmpty() ? "none" : String.join(",", snap.activeActions()),
                        snap.qualityBudgetUsed(), snap.maxQualityBudget(),
                        snap.forecastModel(), snap.forecastConfidence() * 100.0, snap.overhead().emaTickMicros());
            } else {
                overheadLine = "";
            }
            nextUpdate = now + 1_000_000_000L;
        }
        GuiGraphics g = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        g.drawString(font, line, 4, 4, 0xffffff);
        g.drawString(font, controllerLine, 4, 14, 0xffffff);
        g.drawString(font, particleLine, 4, 24, 0xffffff);
        if (!overheadLine.isEmpty()) {
            g.drawString(font, overheadLine, 4, 34, 0xd0e8ff);
        }
        renderMiniGraph(g, graphSamples, 4, overheadLine.isEmpty() ? 36 : 46);
    }

    private static void renderMiniGraph(GuiGraphics g, double[] data, int x, int y) {
        if (data == null || data.length < 4) return;
        int bars = Math.min(60, data.length);
        int start = data.length - bars;
        int height = 18;
        g.fill(x, y, x + bars * 2, y + height, 0x66000000);
        for (int i = 0; i < bars; i++) {
            double ms = data[start + i];
            int h = Math.max(1, Math.min(height, (int) Math.round(ms / 2.5)));
            int color = ms > 33.3 ? 0xffff5555 : (ms > 16.7 ? 0xffffaa44 : 0xff55dd77);
            g.fill(x + i * 2, y + height - h, x + i * 2 + 1, y + height, color);
        }
    }
}
