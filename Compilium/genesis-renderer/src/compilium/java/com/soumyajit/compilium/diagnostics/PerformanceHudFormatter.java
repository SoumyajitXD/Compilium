package com.soumyajit.compilium.diagnostics;

import com.soumyajit.compilium.caie.CaieDiagnosticState;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.extras.DisplayOptions.HudDisplayMetrics;

import java.util.Locale;

/**
 * Formats Performance HUD text lines from {@link FrameTimeStatistics.Summary}
 * and {@link CompiliumConfigSnapshot}. Designed to be invoked only at the
 * configured display update interval, never on every rendered frame.
 */
public final class PerformanceHudFormatter {
    public static final int MAX_LINES = 20;

    public static boolean showsGpuMetric(CompiliumConfigSnapshot snap) {
        HudDisplayMetrics metrics = HudDisplayMetrics.parse(snap.hudDisplayMetrics());
        return PerformanceHudConfig.Mode.parse(snap.hudMode()) != PerformanceHudConfig.Mode.MINIMAL
                && (snap.hudShowGpu() || metrics == HudDisplayMetrics.ON || metrics == HudDisplayMetrics.GPU);
    }

    public record FormattedHud(
            PerformanceHudConfig.Mode mode,
            String[] lines,
            int lineCount,
            int primaryFpsRgb,
            boolean showGraph
    ) { }

    private PerformanceHudFormatter() { }

    public static FormattedHud format(
            CompiliumConfigSnapshot snap,
            FrameTimeStatistics.Summary summary,
            String adaptiveStatusLine,
            String optimizationSummaryLine
    ) {
        return format(snap, summary, summary == null ? Double.NaN : summary.currentFps(),
                adaptiveStatusLine, optimizationSummaryLine);
    }

    public static FormattedHud format(
            CompiliumConfigSnapshot snap,
            FrameTimeStatistics.Summary summary,
            double currentFps,
            String adaptiveStatusLine,
            String optimizationSummaryLine
    ) {
        return format(snap, summary, currentFps, adaptiveStatusLine, optimizationSummaryLine, "GPU: N/A (unsupported)");
    }

    public static FormattedHud format(
            CompiliumConfigSnapshot snap,
            FrameTimeStatistics.Summary summary,
            double currentFps,
            String adaptiveStatusLine,
            String optimizationSummaryLine,
            String gpuStatusLine
    ) {
        return format(snap, summary, currentFps, adaptiveStatusLine, optimizationSummaryLine, gpuStatusLine, "", "");
    }

    public static FormattedHud format(
            CompiliumConfigSnapshot snap,
            FrameTimeStatistics.Summary summary,
            double currentFps,
            String adaptiveStatusLine,
            String optimizationSummaryLine,
            String gpuStatusLine,
            String bottleneckLine,
            String captureLine
    ) {
        return format(snap, summary, currentFps, adaptiveStatusLine, optimizationSummaryLine,
                gpuStatusLine, bottleneckLine, captureLine, null);
    }

    public static FormattedHud format(
            CompiliumConfigSnapshot snap,
            FrameTimeStatistics.Summary summary,
            double currentFps,
            String adaptiveStatusLine,
            String optimizationSummaryLine,
            String gpuStatusLine,
            String bottleneckLine,
            String captureLine,
            CaieDiagnosticState diagnosticState
    ) {
        PerformanceHudConfig.Mode mode = PerformanceHudConfig.Mode.parse(snap.hudMode());
        int fallbackRgb = PerformanceHudConfig.parseRgb(snap.hudTextColor(), 0xFFFFFF);
        int fpsRgb = snap.hudDynamicColor()
                ? PerformanceHudConfig.dynamicFpsRgb(currentFps, snap.targetFps(), fallbackRgb)
                : fallbackRgb;

        String[] lines = new String[MAX_LINES];
        int count = 0;

        if (!Double.isFinite(currentFps) || currentFps <= 0.0D ||
                (mode != PerformanceHudConfig.Mode.MINIMAL && (summary == null || summary.sampleCount() < 2))) {
            lines[count++] = "-- FPS (awaiting samples)";
            return new FormattedHud(mode, lines, count, fallbackRgb, false);
        }

        switch (mode) {
            case MINIMAL -> {
                String fpsText = formatFps(currentFps) + " FPS";
                lines[count++] = fpsText;
                return new FormattedHud(mode, lines, count, fpsRgb, false);
            }
            case DETAILED -> {
                StringBuilder main = new StringBuilder(48);
                main.append(formatFps(currentFps) + " FPS");
                if (snap.hudShowAverageFps()) {
                    main.append(" | AVG " + formatFps(summary.averageFps()));
                }
                if (snap.hudShowOnePercentLow()) {
                    if (Double.isFinite(summary.onePercentLowFps())) {
                        main.append(" | 1% LOW " + formatFps(summary.onePercentLowFps()));
                    } else {
                        main.append(" | 1% LOW --");
                    }
                }
                lines[count++] = main.toString();
                if (snap.hudShowFrameTime()) {
                    lines[count++] = String.format(Locale.ROOT, "%.1f ms (mean %.1f ms)", summary.latestMs(), summary.meanMs());
                }
                count = appendSystemMetrics(snap, lines, count, gpuStatusLine);
                if (snap.hudShowAdaptiveStatus()) {
                    lines[count++] = "Target " + snap.targetFps() + " FPS | HUD samples " + summary.sampleCount()
                            + (summary.sampleCount() < 1000 ? " (0.1% needs 1000)" : "");
                }
                return new FormattedHud(mode, lines, count, fpsRgb, snap.hudGraphVisible());
            }
            case ADVANCED -> {
                StringBuilder row1 = new StringBuilder(64);
                row1.append(formatFps(currentFps) + " FPS");
                if (snap.hudShowAverageFps()) {
                    row1.append(" | AVG " + formatFps(summary.averageFps()));
                }
                double minFps = summary.worstMs() > 0.0D ? (1000.0D / summary.worstMs()) : Double.NaN;
                if (Double.isFinite(minFps)) {
                    row1.append(" | MIN " + formatFps(minFps));
                }
                if (snap.hudShowOnePercentLow()) {
                    row1.append(Double.isFinite(summary.onePercentLowFps())
                            ? " | 1% " + formatFps(summary.onePercentLowFps())
                            : " | 1% --");
                }
                if (snap.hudShowPointOnePercentLow()) {
                    row1.append(Double.isFinite(summary.pointOnePercentLowFps())
                            ? " | 0.1% " + formatFps(summary.pointOnePercentLowFps())
                            : " | 0.1% --");
                }
                lines[count++] = row1.toString();

                if (snap.hudShowFrameTime() || snap.hudShowPercentiles()) {
                    StringBuilder row2 = new StringBuilder(64);
                    if (snap.hudShowFrameTime()) {
                        row2.append(String.format(Locale.ROOT, "Frame interval %.1f ms (mean %.1f)", summary.latestMs(), summary.meanMs()));
                    }
                    if (snap.hudShowPercentiles()) {
                        if (!row2.isEmpty()) row2.append(" | ");
                        row2.append("P95 ").append(formatMs(summary.p95Ms()))
                                .append(" | P99 ").append(formatMs(summary.p99Ms()));
                    }
                    lines[count++] = row2.toString();
                }

                if (snap.hudShowProfile() && count < MAX_LINES) {
                    lines[count++] = "Profile: " + snap.performanceProfile();
                }
                count = appendSystemMetrics(snap, lines, count, gpuStatusLine);
                if (snap.hudShowAdaptiveStatus()) {
                    lines[count++] = "Target " + snap.targetFps() + " FPS | HUD samples " + summary.sampleCount()
                            + (summary.sampleCount() < 1000 ? " (0.1% needs 1000)" : "");
                }

                if (snap.hudShowAdaptiveStatus() && adaptiveStatusLine != null && !adaptiveStatusLine.isEmpty() && count < MAX_LINES) {
                    lines[count++] = adaptiveStatusLine;
                }
                if (snap.hudShowAdaptiveStatus() && diagnosticState != null && diagnosticState.hasDiagnosticDetail() && count < MAX_LINES) {
                    lines[count++] = diagnosticState.formatCompactHudLine();
                }
                if (snap.hudShowAdaptiveStatus() && bottleneckLine != null && !bottleneckLine.isEmpty() && count < MAX_LINES) {
                    for (String line : bottleneckLine.split("\\n", 9)) {
                        if (count < MAX_LINES - 2) lines[count++] = line;
                    }
                }
                if (snap.hudShowOptimizations() && optimizationSummaryLine != null && !optimizationSummaryLine.isEmpty() && count < MAX_LINES) {
                    lines[count++] = optimizationSummaryLine;
                }
                if (captureLine != null && !captureLine.isEmpty() && count < MAX_LINES) {
                    lines[count++] = captureLine;
                }
                return new FormattedHud(mode, lines, count, fpsRgb, snap.hudGraphVisible());
            }
        }
        return new FormattedHud(mode, lines, count, fpsRgb, false);
    }

    private static String formatFps(double value) {
        if (!Double.isFinite(value) || value <= 0.0) return "--";
        if (value < 0.01) return "<0.01";
        return String.format(Locale.ROOT, value < 1.0 ? "%.2f" : "%.0f", value);
    }

    private static String formatMs(double value) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.1f ms", value) : "--";
    }

    private static int appendSystemMetrics(CompiliumConfigSnapshot snap, String[] lines, int count, String gpuStatusLine) {
        HudDisplayMetrics metrics = HudDisplayMetrics.parse(snap.hudDisplayMetrics());
        boolean showRam = snap.hudShowMemory() || metrics == HudDisplayMetrics.ON || metrics == HudDisplayMetrics.RAM;
        boolean showGpu = snap.hudShowGpu() || metrics == HudDisplayMetrics.ON || metrics == HudDisplayMetrics.GPU;
        if (showRam && count < MAX_LINES) {
            Runtime rt = Runtime.getRuntime();
            long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
            long maxMb = rt.maxMemory() / (1024L * 1024L);
            int pct = maxMb > 0L ? (int) Math.min(100L, (usedMb * 100L) / maxMb) : 0;
            lines[count++] = String.format(Locale.ROOT, "MEM %d/%d MB (%d%%)", usedMb, maxMb, pct);
        }
        if (showGpu && count < MAX_LINES) {
            lines[count++] = (gpuStatusLine != null && !gpuStatusLine.isEmpty()) ? gpuStatusLine : "GPU: N/A (unsupported)";
        }
        return count;
    }
}
