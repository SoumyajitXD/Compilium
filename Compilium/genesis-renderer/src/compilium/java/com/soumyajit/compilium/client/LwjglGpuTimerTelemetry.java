package com.soumyajit.compilium.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.soumyajit.compilium.diagnostics.GpuTimerQueryRing;
import org.lwjgl.opengl.ARBTimerQuery;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GLCapabilities;

/**
 * Render-thread-confined LWJGL OpenGL 3.3+ / ARB_timer_query backend for {@link GpuTimerQueryRing}.
 */
public final class LwjglGpuTimerTelemetry {
    private static final GpuTimerQueryRing RING = new GpuTimerQueryRing(new GpuTimerQueryRing.GlBackend() {
        @Override
        public boolean isTimerQuerySupported() {
            GLCapabilities caps = GL.getCapabilities();
            return caps != null && (caps.OpenGL33 || caps.GL_ARB_timer_query);
        }

        @Override
        public int getQueryCounterBits() {
            return GL15C.glGetQueryi(GL33C.GL_TIME_ELAPSED, GL15C.GL_QUERY_COUNTER_BITS);
        }

        @Override
        public int genQuery() {
            return GL15C.glGenQueries();
        }

        @Override
        public void deleteQuery(int queryId) {
            GL15C.glDeleteQueries(queryId);
        }

        @Override
        public void beginTimeElapsed(int queryId) {
            GL15C.glBeginQuery(GL33C.GL_TIME_ELAPSED, queryId);
        }

        @Override
        public void endTimeElapsed() {
            GL15C.glEndQuery(GL33C.GL_TIME_ELAPSED);
        }

        @Override
        public boolean isResultAvailable(int queryId) {
            return GL15C.glGetQueryObjecti(queryId, GL15C.GL_QUERY_RESULT_AVAILABLE) != 0;
        }

        @Override
        public long getResultNanos(int queryId) {
            GLCapabilities caps = GL.getCapabilities();
            if (caps != null && caps.OpenGL33) {
                return GL33C.glGetQueryObjecti64(queryId, GL15C.GL_QUERY_RESULT);
            }
            return ARBTimerQuery.glGetQueryObjecti64(queryId, GL15C.GL_QUERY_RESULT);
        }

        @Override
        public boolean hasActiveTimeElapsedQuery() {
            return GL15C.glGetQueryi(GL33C.GL_TIME_ELAPSED, GL15C.GL_CURRENT_QUERY) != 0;
        }
    });

    private static volatile boolean enabled;
    private static volatile boolean pendingDispose;

    private LwjglGpuTimerTelemetry() { }

    public static void setEnabled(boolean enable) {
        if (!enable && enabled) {
            enabled = false;
            if (RenderSystem.isOnRenderThread()) {
                RING.dispose();
                pendingDispose = false;
            } else {
                pendingDispose = true;
            }
        } else {

            enabled = enable;
        }
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void beginFrame() {
        if (!RenderSystem.isOnRenderThread()) return;
        if (pendingDispose) {
            RING.dispose();
            pendingDispose = false;
        }
        if (enabled) {
            RING.beginFrame();
        }
    }

    public static void endFrame() {
        if (!RenderSystem.isOnRenderThread()) return;
        if (pendingDispose) {
            RING.dispose();
            pendingDispose = false;
            return;
        }
        if (enabled) {
            RING.endFrame();
        }
    }

    public static void dispose() {
        if (RenderSystem.isOnRenderThread()) {
            RING.dispose();
            pendingDispose = false;
        } else {
            pendingDispose = true;
        }
    }

    public static String hudLine(long now) {
        if (!enabled) {
            return "GPU: N/A (disabled)";
        }
        return RING.formatHudLine(now);
    }

    public static double latestGpuMs() {
        return enabled ? RING.latestGpuMs() : Double.NaN;
    }

    public static double emaGpuMs() {
        return enabled ? RING.emaGpuMs() : Double.NaN;
    }

    public static boolean isAvailable() {
        return enabled && RING.capability() == GpuTimerQueryRing.Capability.SUPPORTED && Double.isFinite(RING.latestGpuMs());
    }

    static long issuedAt() { return RING.latestIssuedAtNanos(); }

    static boolean hasSampleIssuedSince(long windowStart) {
        long age = System.nanoTime() - RING.latestIssuedAtNanos();
        return isAvailable() && age >= 0 && age < 500_000_000L && RING.latestIssuedAtNanos() - windowStart >= 0;
    }
}
