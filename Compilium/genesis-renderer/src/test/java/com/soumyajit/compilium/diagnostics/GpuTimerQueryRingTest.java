package com.soumyajit.compilium.diagnostics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GpuTimerQueryRingTest {
    @Test void resetClosesOwnedQueryAndDropsPendingResults() {
        var gl = new FakeGlBackend();
        var ring = new GpuTimerQueryRing(gl, 3);
        ring.beginFrame(1);
        ring.endFrame();
        ring.beginFrame(2);
        ring.dispose();
        assertEquals(2, gl.endedCount);
        gl.resultAvailable = true;
        ring.beginFrame(3);
        assertTrue(Double.isNaN(ring.latestGpuMs()));
        ring.endFrame();
        ring.beginFrame(4);
        assertEquals(3, ring.latestIssuedAtNanos());
        ring.dispose();
    }

    private static final class FakeGlBackend implements GpuTimerQueryRing.GlBackend {
        boolean supported = true;
        int counterBits = 64;
        int nextId = 1;
        int deletedCount = 0;
        boolean resultAvailable = false;
        long nextResultNanos = 3_500_000L;
        boolean activeExternalQuery = false;
        int begunCount = 0;
        int endedCount = 0;

        @Override public boolean isTimerQuerySupported() { return supported; }
        @Override public int getQueryCounterBits() { return counterBits; }
        @Override public int genQuery() { return nextId++; }
        @Override public void deleteQuery(int queryId) { deletedCount++; }
        @Override public void beginTimeElapsed(int queryId) { begunCount++; }
        @Override public void endTimeElapsed() { endedCount++; }
        @Override public boolean isResultAvailable(int queryId) { return resultAvailable; }
        @Override public long getResultNanos(int queryId) { return nextResultNanos; }
        @Override public boolean hasActiveTimeElapsedQuery() { return activeExternalQuery; }
    }

    @Test
    void nonBlockingDelayedAvailabilityAndRingBackpressure() {
        FakeGlBackend gl = new FakeGlBackend();
        GpuTimerQueryRing ring = new GpuTimerQueryRing(gl, 3);

        // First 3 frames fill the ring while results are not yet available.
        for (int i = 0; i < 3; i++) {
            ring.beginFrame(i + 1);
            ring.endFrame();
        }
        assertEquals(GpuTimerQueryRing.Capability.SUPPORTED, ring.capability());
        assertEquals(3, gl.begunCount);
        assertEquals(3, gl.endedCount);
        assertEquals("GPU: -- ms (GL timer)", ring.formatHudLine(3));

        // 4th frame: ring is full and results still not available -> skips without blocking.
        ring.beginFrame(4);
        ring.endFrame();
        assertEquals(3, gl.begunCount);
        assertEquals(1L, ring.saturatedSkips());

        // Now GPU finishes queries: next beginFrame polls and updates EMA.
        gl.resultAvailable = true;
        gl.nextResultNanos = 4_200_000L; // 4.2 ms
        ring.beginFrame(5);
        ring.endFrame();
        assertTrue(Double.isFinite(ring.latestGpuMs()));
        assertEquals(4.2, ring.latestGpuMs(), 0.01);
        assertEquals(3, ring.latestIssuedAtNanos(), "the delayed result retains its issue time");
        assertEquals("GPU: 4.2 ms (GL timer)", ring.formatHudLine(2_000_000_002L));
        assertEquals("GPU: -- ms (GL timer)", ring.formatHudLine(2_000_000_003L));
        assertEquals("GPU: -- ms (GL timer)", ring.formatHudLine(2));

        ring.dispose();
        assertEquals(3, gl.deletedCount);
    }

    @Test
    void unsupportedAndZeroBitsReportClearNaReason() {
        FakeGlBackend glUnsupported = new FakeGlBackend();
        glUnsupported.supported = false;
        GpuTimerQueryRing r1 = new GpuTimerQueryRing(glUnsupported);
        r1.beginFrame();
        assertEquals(GpuTimerQueryRing.Capability.UNSUPPORTED, r1.capability());
        assertEquals("GPU: N/A (unsupported)", r1.formatHudLine(0));

        FakeGlBackend glZeroBits = new FakeGlBackend();
        glZeroBits.counterBits = 0;
        GpuTimerQueryRing r2 = new GpuTimerQueryRing(glZeroBits);
        r2.beginFrame();
        assertEquals(GpuTimerQueryRing.Capability.UNSUPPORTED, r2.capability());
        assertEquals("GPU: N/A (0 timer bits)", r2.formatHudLine(0));
    }

    @Test
    void skipsWhenExternalTimeElapsedQueryIsActive() {
        FakeGlBackend gl = new FakeGlBackend();
        gl.activeExternalQuery = true;
        GpuTimerQueryRing ring = new GpuTimerQueryRing(gl, 3);
        ring.beginFrame();
        ring.endFrame();
        assertEquals(0, gl.begunCount);
        assertEquals(0, gl.endedCount);
        assertEquals(1L, ring.conflictSkips());
    }
}
