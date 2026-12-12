package com.soumyajit.compilium.diagnostics;

import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.extras.DisplayOptions.HudDisplayMetrics;

import java.util.Locale;

/**
 * Formats Performance HUD text lines from {@link FrameTimeStatistics.Summary}
 * and {@link CompiliumConfigSnapshot}. Designed to be invoked only at the
 * configured display update interval, never on every rendered frame.
 */
public final class PerformanceHudFormatter {
    public static final int MAX_LINES = 9;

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
                String fpsText = String.format(Locale.ROOT, "%.0f FPS", currentFps);
                lines[count++] = fpsText;
                return new FormattedHud(mode, lines, count, fpsRgb, false);
            }
            case DETAILED -> {
                StringBuilder main = new StringBuilder(48);
                main.append(String.format(Locale.ROOT, "%.0f FPS", currentFps));
                if (snap.hudShowAverageFps()) {
                    main.append(String.format(Locale.ROOT, " | AVG %.0f", summary.averageFps()));
                }
                if (snap.hudShowOnePercentLow()) {
                    if (Double.isFinite(summary.onePercentLowFps())) {
                        main.append(String.format(Locale.ROOT, " | 1%% LOW %.0f", summary.onePercentLowFps()));
                    } else {
                        main.append(" | 1% LOW --");
                    }
                }
                lines[count++] = main.toString();
                if (snap.hudShowFrameTime()) {
                    lines[count++] = String.format(Locale.ROOT, "%.1f ms (mean %.1f ms)", summary.latestMs(), summary.meanMs());
                }
                count = appendSystemMetrics(snap, lines, count);
                return new FormattedHud(mode, lines, count, fpsRgb, snap.hudGraphVisible());
            }
            case ADVANCED -> {
                StringBuilder row1 = new StringBuilder(64);
                row1.append(String.format(Locale.ROOT, "%.0f FPS", currentFps));
                if (snap.hudShowAverageFps()) {
                    row1.append(String.format(Locale.ROOT, " | AVG %.0f", summary.averageFps()));
                }
                double minFps = summary.worstMs() > 0.0D ? (1000.0D / summary.worstMs()) : Double.NaN;
                if (Double.isFinite(minFps)) {
                    row1.append(String.format(Locale.ROOT, " | MIN %.0f", minFps));
                }
                if (snap.hudShowOnePercentLow()) {
                    row1.append(Double.isFinite(summary.onePercentLowFps())
                            ? String.format(Locale.ROOT, " | 1%% %.0f", summary.onePercentLowFps())
                            : " | 1% --");
                }
                if (snap.hudShowPointOnePercentLow()) {
                    row1.append(Double.isFinite(summary.pointOnePercentLowFps())
                            ? String.format(Locale.ROOT, " | 0.1%% %.0f", summary.pointOnePercentLowFps())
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
                count = appendSystemMetrics(snap, lines, count);

                if (snap.hudShowAdaptiveStatus() && adaptiveStatusLine != null && !adaptiveStatusLine.isEmpty() && count < MAX_LINES) {
                    lines[count++] = adaptiveStatusLine;
                }
                if (snap.hudShowOptimizations() && optimizationSummaryLine != null && !optimizationSummaryLine.isEmpty() && count < MAX_LINES) {
                    lines[count++] = optimizationSummaryLine;
                }
                return new FormattedHud(mode, lines, count, fpsRgb, snap.hudGraphVisible());
            }
        }
        return new FormattedHud(mode, lines, count, fpsRgb, false);
    }

    private static String formatMs(double value) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.1f ms", value) : "--";
    }

    private static int appendSystemMetrics(CompiliumConfigSnapshot snap, String[] lines, int count) {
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
            lines[count++] = "GPU: N/A (unsupported)";
        }
        return count;
    }
}
