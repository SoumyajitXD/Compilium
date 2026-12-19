package com.soumyajit.compilium.diagnostics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkCaptureSessionTest {
    @Test
    void excludesWarmupAndExportsCsvAndJson(@TempDir Path dir) throws Exception {
        BenchmarkCaptureSession session = new BenchmarkCaptureSession(200);
        long t0 = 1_000_000_000L;
        session.start(2, 1, t0);
        assertEquals(BenchmarkCaptureSession.State.WARMING_UP, session.state());

        // 5 warm-up frames
        for (int i = 0; i < 5; i++) {
            assertFalse(session.recordFrame(12.0, t0 + i * 100_000_000L));
        }
        assertEquals(5, session.warmupExcludedFrames());
        assertEquals(0, session.sampleCount());

        // 120 measured frames inside the 2s window
        long recStart = t0 + 1_000_000_000L;
        for (int i = 0; i < 120; i++) {
            double ms = (i == 60) ? 40.0 : 8.0;
            assertTrue(session.recordFrame(ms, recStart + i * 10_000_000L));
        }
        assertEquals(BenchmarkCaptureSession.State.RECORDING, session.state());
        assertEquals(120, session.sampleCount());

        // Frame past duration auto-stops
        assertFalse(session.recordFrame(8.0, recStart + 2_000_000_001L));
        assertEquals(BenchmarkCaptureSession.State.COMPLETED, session.state());

        var meta = new BenchmarkCaptureSession.CaptureMetadata(
                "1.0.1-dev.2", "AGGRESSIVE", 150, true, "ACTIVE",
                List.of("entity_dist_slight"),
                Map.of("skipEmptyParticleBuckets", true),
                "Intel Core i3-12100", 8, "Intel UHD Graphics 730", "4.6", "Windows 11", "17.0.17"
        );
        var result = session.exportToDirectory(dir, "test-capture", meta);
        assertTrue(Files.exists(result.csvPath()));
        assertTrue(Files.exists(result.jsonPath()));
        assertEquals(5, result.warmupExcludedFrames());
        assertEquals(120, result.summary().base().sampleCount());
        assertEquals(1, result.summary().framesOver16Ms());
        assertEquals(1, result.summary().framesOver33Ms());
        assertEquals(0, result.summary().framesOver100Ms());

        List<String> csvLines = Files.readAllLines(result.csvPath());
        assertEquals(121, csvLines.size());
        assertEquals("frame_index,interval_ms", csvLines.get(0));

        String json = Files.readString(result.jsonPath());
        assertTrue(json.contains("\"warmupExcludedFrames\": 5"));
        assertTrue(json.contains("\"compiliumVersion\": \"1.0.1-dev.2\""));
        assertTrue(json.contains("\"validCapture\": true"));
        assertTrue(json.contains("\"entity_dist_slight\""));
    }

    @Test
    void enforcesBoundedCapacityAndReset() {
        BenchmarkCaptureSession session = new BenchmarkCaptureSession(16);
        long t0 = 1_000_000_000L;
        session.start(60, 0, t0);
        for (int i = 0; i < 20; i++) {
            session.recordFrame(10.0, t0 + i * 1_000_000L);
        }
        assertEquals(16, session.sampleCount());
        assertTrue(session.isTruncated());
        assertEquals(BenchmarkCaptureSession.State.COMPLETED, session.state());

        session.reset();
        assertEquals(BenchmarkCaptureSession.State.IDLE, session.state());
        assertEquals(0, session.sampleCount());
        assertFalse(session.isTruncated());
    }

    @Test
    void handlesCancellationAndWorldTransitionValidity() {
        BenchmarkCaptureSession session = new BenchmarkCaptureSession(64);
        long t0 = 1_000_000_000L;
        session.start(60, 0, t0);
        session.recordFrame(10.0, t0 + 1_000_000L);
        session.onWorldTransition(t0 + 2_000_000L);
        assertEquals(BenchmarkCaptureSession.State.COMPLETED, session.state());
        assertTrue(session.isWorldTransitioned());
        assertFalse(session.isValidCapture());
        assertEquals("world transition interrupted capture", session.validityReason());

        session.start(60, 0, t0 + 5_000_000L);
        session.recordFrame(10.0, t0 + 6_000_000L);
        session.cancel();
        assertEquals(BenchmarkCaptureSession.State.IDLE, session.state());
        assertTrue(session.isCancelled());
        assertEquals(0, session.sampleCount());
    }
}
