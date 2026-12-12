package com.soumyajit.compilium.extras;

import com.mojang.blaze3d.platform.Window;
import com.soumyajit.compilium.Compilium;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.extras.DisplayOptions.BorderlessAttachMode;
import com.soumyajit.compilium.extras.DisplayOptions.FullscreenMode;
import net.minecraft.client.Minecraft;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;
import java.util.List;

/**
 * Manages Windowed, Borderless Fullscreen, and Exclusive Fullscreen transitions
 * safely on the render thread without recreating the OpenGL context.
 */
public final class BorderlessFullscreenController {
    public record MonitorRect(int x, int y, int width, int height) {
        public int area() {
            return Math.max(0, width) * Math.max(0, height);
        }
    }

    private static volatile FullscreenMode activeMode = FullscreenMode.WINDOWED;
    private static int savedX = 100;
    private static int savedY = 100;
    private static int savedWidth = 854;
    private static int savedHeight = 480;
    private static boolean hasSavedBounds;
    private static boolean applying;

    private BorderlessFullscreenController() { }

    public static FullscreenMode activeMode() {
        return activeMode;
    }

    public static boolean isApplying() {
        return applying;
    }

    /**
     * Pure-Java multi-monitor selection: picks the monitor with the largest intersection area
     * with the given window rectangle, falling back to the monitor containing the center,
     * then the primary (index 0) monitor.
     */
    public static MonitorRect selectBestMonitor(MonitorRect windowRect, List<MonitorRect> monitors) {
        if (monitors == null || monitors.isEmpty()) {
            return new MonitorRect(0, 0, 1920, 1080);
        }
        if (windowRect == null) {
            return monitors.get(0);
        }
        MonitorRect best = monitors.get(0);
        long bestOverlap = -1L;
        int wx2 = windowRect.x() + Math.max(1, windowRect.width());
        int wy2 = windowRect.y() + Math.max(1, windowRect.height());
        for (MonitorRect m : monitors) {
            int ix1 = Math.max(windowRect.x(), m.x());
            int iy1 = Math.max(windowRect.y(), m.y());
            int ix2 = Math.min(wx2, m.x() + m.width());
            int iy2 = Math.min(wy2, m.y() + m.height());
            long overlap = (long) Math.max(0, ix2 - ix1) * (long) Math.max(0, iy2 - iy1);
            if (overlap > bestOverlap) {
                bestOverlap = overlap;
                best = m;
            }
        }
        return best;
    }

    /** Applies the configured display mode on the Minecraft render thread. */
    public static void applyMode(FullscreenMode targetMode) {
        if (targetMode == null) {
            targetMode = FullscreenMode.WINDOWED;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            activeMode = targetMode;
            return;
        }
        if (!mc.isSameThread()) {
            final FullscreenMode mode = targetMode;
            mc.execute(() -> applyMode(mode));
            return;
        }
        if (applying) {
            return;
        }
        applying = true;
        try {
            Window window = mc.getWindow();
            long handle = window.getWindow();
            if (handle == 0L) {
                return;
            }
            if (activeMode == FullscreenMode.WINDOWED && !window.isFullscreen()) {
                captureWindowBounds(handle);
            }

            switch (targetMode) {
                case WINDOWED -> applyWindowed(mc, window, handle);
                case BORDERLESS -> applyBorderless(mc, window, handle);
                case FULLSCREEN -> applyExclusiveFullscreen(mc, window, handle);
            }
            activeMode = targetMode;
        } catch (Throwable t) {
            Compilium.LOGGER.warn("Failed to apply display mode {}: {}", targetMode, t.toString());
        } finally {
            applying = false;
        }
    }

    private static void captureWindowBounds(long handle) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer xBuf = stack.mallocInt(1);
            IntBuffer yBuf = stack.mallocInt(1);
            IntBuffer wBuf = stack.mallocInt(1);
            IntBuffer hBuf = stack.mallocInt(1);
            GLFW.glfwGetWindowPos(handle, xBuf, yBuf);
            GLFW.glfwGetWindowSize(handle, wBuf, hBuf);
            int w = wBuf.get(0);
            int h = hBuf.get(0);
            if (w >= 320 && h >= 240) {
                savedX = xBuf.get(0);
                savedY = yBuf.get(0);
                savedWidth = w;
                savedHeight = h;
                hasSavedBounds = true;
            }
        }
    }

    private static void applyWindowed(Minecraft mc, Window window, long handle) {
        if (window.isFullscreen()) {
            window.toggleFullScreen();
        }
        mc.options.fullscreen().set(false);
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_AUTO_ICONIFY, GLFW.GLFW_TRUE);
        int w = hasSavedBounds ? savedWidth : 854;
        int h = hasSavedBounds ? savedHeight : 480;
        int x = hasSavedBounds ? savedX : 100;
        int y = hasSavedBounds ? savedY : 100;
        GLFW.glfwSetWindowMonitor(handle, 0L, x, y, w, h, GLFW.GLFW_DONT_CARE);
        mc.resizeDisplay();
    }

    private static void applyBorderless(Minecraft mc, Window window, long handle) {
        if (window.isFullscreen()) {
            window.toggleFullScreen();
        }
        mc.options.fullscreen().set(false);
        MonitorRect target = findTargetMonitor(handle);
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_AUTO_ICONIFY, GLFW.GLFW_FALSE);
        GLFW.glfwSetWindowMonitor(handle, 0L, target.x(), target.y(), target.width(), target.height(), GLFW.GLFW_DONT_CARE);
        mc.resizeDisplay();
    }

    private static void applyExclusiveFullscreen(Minecraft mc, Window window, long handle) {
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_AUTO_ICONIFY, GLFW.GLFW_TRUE);
        if (!window.isFullscreen()) {
            window.toggleFullScreen();
        }
        mc.options.fullscreen().set(window.isFullscreen());
    }

    private static MonitorRect findTargetMonitor(long handle) {
        MonitorRect winRect;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer xBuf = stack.mallocInt(1);
            IntBuffer yBuf = stack.mallocInt(1);
            IntBuffer wBuf = stack.mallocInt(1);
            IntBuffer hBuf = stack.mallocInt(1);
            GLFW.glfwGetWindowPos(handle, xBuf, yBuf);
            GLFW.glfwGetWindowSize(handle, wBuf, hBuf);
            winRect = new MonitorRect(xBuf.get(0), yBuf.get(0), wBuf.get(0), hBuf.get(0));
        }

        PointerBuffer monitors = GLFW.glfwGetMonitors();
        if (monitors == null || monitors.limit() == 0) {
            return new MonitorRect(0, 0, 1920, 1080);
        }
        java.util.List<MonitorRect> rects = new java.util.ArrayList<>(monitors.limit());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer mx = stack.mallocInt(1);
            IntBuffer my = stack.mallocInt(1);
            for (int i = 0; i < monitors.limit(); i++) {
                long mon = monitors.get(i);
                GLFWVidMode mode = GLFW.glfwGetVideoMode(mon);
                if (mode == null) continue;
                GLFW.glfwGetMonitorPos(mon, mx, my);
                rects.add(new MonitorRect(mx.get(0), my.get(0), mode.width(), mode.height()));
            }
        }
        return selectBestMonitor(winRect, rects);
    }

    /** Handles F11 key press according to {@code extras.borderlessAttachModeF11}. Returns true if handled. */
    public static boolean handleF11Press(BorderlessAttachMode attachMode) {
        if (attachMode == null || attachMode == BorderlessAttachMode.OFF) {
            return false;
        }
        FullscreenMode next = nextModeForF11(activeMode, attachMode);
        applyMode(next);
        CompiliumConfigService svc = CompiliumConfigService.globalOrNull();
        if (svc != null) {
            try {
                CompiliumConfigService.EditSession edit = svc.beginEdit();
                edit.set("extras.fullscreenMode", next.name());
                edit.apply();
            } catch (Throwable t) {
                Compilium.LOGGER.warn("Failed to persist F11 display mode {}: {}", next, t.toString());
            }
        }
        return true;
    }

    public static FullscreenMode nextModeForF11(FullscreenMode current, BorderlessAttachMode attachMode) {
        if (attachMode == BorderlessAttachMode.REPLACE) {
            return current == FullscreenMode.BORDERLESS ? FullscreenMode.WINDOWED : FullscreenMode.BORDERLESS;
        }
        // ATTACH: cycle WINDOWED -> BORDERLESS -> FULLSCREEN -> WINDOWED
        return switch (current) {
            case WINDOWED -> FullscreenMode.BORDERLESS;
            case BORDERLESS -> FullscreenMode.FULLSCREEN;
            case FULLSCREEN -> FullscreenMode.WINDOWED;
        };
    }
}
