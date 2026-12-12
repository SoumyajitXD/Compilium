package io.compilium.benchmarkrecorder;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NeutralRecorderSessionTest {
    private static NeutralRecorderSession measuring() {
        NeutralRecorderSession s = new NeutralRecorderSession("stationary");
        for (int i = 0; i < NeutralRecorderSession.SETTLE_TICKS; i++) s.advanceClock();
        return s;
    }

    @Test void activation_and_measurement_boundaries() {
        assertEquals("off", NeutralRecorderSession.modeFromProperty(null));
        assertThrows(IllegalArgumentException.class, () -> NeutralRecorderSession.modeFromProperty("unexpected"));
        NeutralRecorderSession off = new NeutralRecorderSession(null);
        for (int i = 0; i < 600; i++) off.advanceClock();
        off.recordFrame(1);
        assertTrue(off.frames().isEmpty());

        NeutralRecorderSession s = new NeutralRecorderSession("stationary");
        s.recordFrame(1);
        for (int i = 0; i < 599; i++) s.advanceClock();
        assertEquals("SETTLE", s.phase());
        s.recordFrame(2);
        s.advanceClock();
        s.recordFrame(3);
        for (int i = 0; i < NeutralRecorderSession.MEASUREMENT_TICKS; i++) s.advanceClock();
        s.recordFrame(4);
        assertEquals("COMPLETE", s.phase());
        assertEquals(List.of(3L), s.frames());
    }

    @Test void interruptions_fail_closed() {
        for (String reason : new String[]{"paused", "focus_lost", "world_transition"}) {
            NeutralRecorderSession s = measuring();
            Object world = new Object();
            s.observe(world, true, true, false);
            s.recordFrame(1);
            s.observe(reason.equals("world_transition") ? new Object() : world, true,
                !reason.equals("focus_lost"), reason.equals("paused"));
            s.recordFrame(2);
            assertEquals(reason, s.invalidReason());
            assertEquals(1, s.frames().size());
            JsonObject result = JsonParser.parseString(s.resultJson()).getAsJsonObject();
            assertFalse(result.get("sessionValid").getAsBoolean());
            assertFalse(result.has("p95FrameMs"));
        }
    }

    @Test void invalid_or_incomplete_timing_is_not_accepted() {
        NeutralRecorderSession s = measuring();
        s.recordFrame(5); s.recordFrame(5); s.recordFrame(6);
        assertEquals("non_increasing_timestamps", s.invalidReason());
        assertEquals(1, s.frames().size());
        assertFalse(JsonParser.parseString(measuring().resultJson()).getAsJsonObject().get("sessionValid").getAsBoolean());
    }

    @Test void deterministic_smoke_includes_long_stall_and_writes_parseable_unique_files(@TempDir Path dir) throws Exception {
        NeutralRecorderSession s = measuring();
        long t = 0;
        s.recordFrame(t);
        for (int i = 0; i < 99; i++) { t += 10_000_000L; s.recordFrame(t); }
        t += 1_000_000_000L; s.recordFrame(t);
        for (int i = 0; i < NeutralRecorderSession.MEASUREMENT_TICKS; i++) s.advanceClock();
        s.writeResult(dir); s.writeResult(dir);
        try (var paths = Files.list(dir)) {
            var files = paths.toList();
            assertEquals(2, files.size());
            JsonObject result = JsonParser.parseString(Files.readString(files.get(0))).getAsJsonObject();
            assertTrue(result.get("sessionValid").getAsBoolean());
            assertEquals(100, result.get("frameCount").getAsInt());
            assertEquals(10, result.get("p95FrameMs").getAsDouble());
            assertEquals(10, result.get("p99FrameMs").getAsDouble());
            assertTrue(result.get("p999FrameMs").isJsonNull());
            assertEquals(1000, result.get("worstFrameMs").getAsDouble());
            assertEquals(1, result.get("longFramesOver50ms").getAsInt());
            assertEquals(101, result.getAsJsonArray("frameEndTimestampsNanos").size());
            assertEquals(1.0, result.get("pointOnePercentLowFps").getAsDouble(), 0.001);
        }
    }

    @Test void p999_and_point_one_percent_low_populate_at_1000_frames() {
        NeutralRecorderSession s = new NeutralRecorderSession("rotation", 0, 100, false, 0.3F, List.of());
        s.advanceClock();
        long t = 0;
        s.recordFrame(t);
        for (int i = 0; i < 999; i++) { t += 10_000_000L; s.recordFrame(t); }
        t += 500_000_000L; s.recordFrame(t);
        for (int i = 0; i < 100; i++) s.advanceClock();
        JsonObject result = JsonParser.parseString(s.resultJson()).getAsJsonObject();
        assertTrue(result.get("sessionValid").getAsBoolean());
        assertEquals(10.0, result.get("p999FrameMs").getAsDouble(), 0.0001);
        assertEquals(2.0, result.get("pointOnePercentLowFps").getAsDouble(), 0.001);
    }

    @Test void shutdown_before_completion_marks_aborted() {
        NeutralRecorderSession s = new NeutralRecorderSession("gui", 10, 20, false, 0.0F, List.of());
        s.advanceClock();
        s.onShutdown();
        assertEquals("aborted_before_complete", s.invalidReason());
        assertFalse(JsonParser.parseString(s.resultJson()).getAsJsonObject().get("sessionValid").getAsBoolean());
    }

    @Test void parses_multi_leg_route() {
        var legs = NeutralRecorderSession.parseRoute("90,0,300,true;180,-5,300");
        assertEquals(2, legs.size());
        assertEquals(90.0F, legs.get(0).yaw());
        assertTrue(legs.get(0).sprint());
        assertEquals(300, legs.get(0).ticks());
        assertEquals(180.0F, legs.get(1).yaw());
        assertEquals(-5.0F, legs.get(1).pitch());
        assertFalse(legs.get(1).sprint());
    }
}
