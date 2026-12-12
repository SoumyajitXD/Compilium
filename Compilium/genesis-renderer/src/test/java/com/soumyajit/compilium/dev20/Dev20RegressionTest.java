package com.soumyajit.compilium.dev20;

import com.soumyajit.compilium.client.CompiliumClient;
import com.soumyajit.compilium.client.CompiliumOptionStorage;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.diagnostics.FrameTimeRecorder;
import com.soumyajit.compilium.diagnostics.FrameTimeStatistics;
import com.soumyajit.compilium.extras.BorderlessFullscreenController;
import com.soumyajit.compilium.extras.CompiliumFogController;
import com.soumyajit.compilium.extras.DisplayOptions;
import com.soumyajit.compilium.extras.TrueDarknessEngine;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class Dev20RegressionTest {

    @Test
    void fifteenSecondWindowRetainsFull240FpsCapacity() {
        FrameTimeRecorder recorder = CompiliumClient.frameTimes();
        recorder.reset();
        assertTrue(recorder.capacity() >= 8192, "Recorder capacity must cover >= 15s at high FPS");

        long t = 1_000_000_000L;
        long stepNanos = 4_166_667L; // ~240 FPS
        recorder.recordNanos(t);
        for (int i = 0; i < 3600; i++) {
            t += stepNanos;
            recorder.recordNanos(t);
        }
        double[] buf = new double[8192];
        int copied = recorder.copyWithinSeconds(15, t, buf);
        assertEquals(3600, copied, "15s window at 240 FPS must retain all 3600 samples without truncation");

        FrameTimeStatistics.Summary summary = FrameTimeStatistics.summarize(buf, copied);
        assertEquals(240.0, summary.averageFps(), 0.5);
        assertTrue(Double.isFinite(summary.onePercentLowFps()));
        assertTrue(Double.isFinite(summary.pointOnePercentLowFps()));
    }

    @Test
    void trueDarknessModesAndShaderYieldBehaveDeterministically() {
        CompiliumConfigSnapshot defaults = CompiliumConfigSnapshot.defaults();
        assertFalse(TrueDarknessEngine.isDarknessActive(
                TrueDarknessEngine.Mode.OFF, "minecraft:overworld", true, false, defaults));
        assertTrue(TrueDarknessEngine.isDarknessActive(
                TrueDarknessEngine.Mode.DARK, "minecraft:overworld", true, false, defaults));
        assertFalse(TrueDarknessEngine.isDarknessActive(
                TrueDarknessEngine.Mode.PITCH_BLACK, "minecraft:overworld", true, true, defaults));

        int base = 0xFF808080; // R=128, G=128, B=128
        int dim = TrueDarknessEngine.transformLightmapPixel(base, 0, 0, TrueDarknessEngine.Mode.DIM.floor(), 0.0f, false, 0.0f, 0.0f);
        int pitch = TrueDarknessEngine.transformLightmapPixel(base, 0, 0, TrueDarknessEngine.Mode.PITCH_BLACK.floor(), 0.0f, false, 0.0f, 0.0f);
        assertTrue((dim & 0xFF) > (pitch & 0xFF));
        assertEquals(0, pitch & 0xFF);

        // Night vision and blockLightOnly preserve original pixel
        assertEquals(base, TrueDarknessEngine.transformLightmapPixel(base, 0, 0, 0.0f, 0.0f, false, 1.0f, 0.0f));
        assertEquals(base, TrueDarknessEngine.transformLightmapPixel(base, 8, 0, 0.0f, 0.0f, true, 0.0f, 0.0f));
    }

    @Test
    void optionStorageStagingAndDiscard() {
        CompiliumOptionStorage storage = CompiliumOptionStorage.INSTANCE;
        storage.discard();
        assertFalse(storage.getData().hasStaged());
        storage.getData().set("extras.zoomFactor", 6.0);
        assertTrue(storage.getData().hasStaged());
        assertEquals(6.0, storage.getData().getDouble("extras.zoomFactor"), 1e-6);
        storage.discard();
        assertFalse(storage.getData().hasStaged());
    }

    @Test
    void borderlessF11TransitionsAndMonitorSelection() {
        assertEquals(DisplayOptions.FullscreenMode.BORDERLESS,
                BorderlessFullscreenController.nextModeForF11(DisplayOptions.FullscreenMode.WINDOWED, DisplayOptions.BorderlessAttachMode.ATTACH));
        assertEquals(DisplayOptions.FullscreenMode.FULLSCREEN,
                BorderlessFullscreenController.nextModeForF11(DisplayOptions.FullscreenMode.BORDERLESS, DisplayOptions.BorderlessAttachMode.ATTACH));
        assertEquals(DisplayOptions.FullscreenMode.WINDOWED,
                BorderlessFullscreenController.nextModeForF11(DisplayOptions.FullscreenMode.FULLSCREEN, DisplayOptions.BorderlessAttachMode.ATTACH));

        assertEquals(DisplayOptions.FullscreenMode.BORDERLESS,
                BorderlessFullscreenController.nextModeForF11(DisplayOptions.FullscreenMode.WINDOWED, DisplayOptions.BorderlessAttachMode.REPLACE));
        assertEquals(DisplayOptions.FullscreenMode.WINDOWED,
                BorderlessFullscreenController.nextModeForF11(DisplayOptions.FullscreenMode.BORDERLESS, DisplayOptions.BorderlessAttachMode.REPLACE));

        var m1 = new BorderlessFullscreenController.MonitorRect(0, 0, 1920, 1080);
        var m2 = new BorderlessFullscreenController.MonitorRect(1920, 0, 2560, 1440);
        var win = new BorderlessFullscreenController.MonitorRect(2000, 100, 1280, 720);
        assertEquals(m2, BorderlessFullscreenController.selectBestMonitor(win, List.of(m1, m2)));
    }

    @Test
    void fogYieldsToShaders() {
        CompiliumConfigSnapshot snap = CompiliumConfigSnapshot.defaults();
        assertTrue(CompiliumFogController.isTerrainFogEnabled("minecraft:overworld", true, snap));
        assertEquals(1.0f, CompiliumFogController.computeFogColorScale("minecraft:the_nether", true, snap), 1e-6f);
    }
}
