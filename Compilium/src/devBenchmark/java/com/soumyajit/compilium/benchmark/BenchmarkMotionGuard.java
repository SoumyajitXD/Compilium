package com.soumyajit.compilium.benchmark;

/**
 * Small render-thread-only guard that invalidates a fixed-view benchmark when
 * the player/camera moves. It deliberately records the largest observed drift
 * instead of trying to correct or hide it.
 */
public final class BenchmarkMotionGuard {
    private static final double POSITION_EPSILON = 0.01D;
    private static final float ROTATION_EPSILON = 0.10F;
    private final double startX, startY, startZ;
    private final float startYaw, startPitch;
    private double maxPositionDrift;
    private float maxRotationDrift;

    private BenchmarkMotionGuard(double x, double y, double z, float yaw, float pitch) {
        this.startX = x; this.startY = y; this.startZ = z;
        this.startYaw = yaw; this.startPitch = pitch;
    }

    public static BenchmarkMotionGuard capture(double x, double y, double z, float yaw, float pitch) {
        return new BenchmarkMotionGuard(x, y, z, yaw, pitch);
    }

    public void observe(double x, double y, double z, float yaw, float pitch) {
        if (!finite(x, y, z, yaw, pitch)) return;
        double dx = x - startX, dy = y - startY, dz = z - startZ;
        maxPositionDrift = Math.max(maxPositionDrift, Math.sqrt(dx * dx + dy * dy + dz * dz));
        maxRotationDrift = Math.max(maxRotationDrift, Math.max(angleDistance(yaw, startYaw), angleDistance(pitch, startPitch)));
    }

    public boolean moved() { return maxPositionDrift > POSITION_EPSILON || maxRotationDrift > ROTATION_EPSILON; }
    public double maxPositionDrift() { return maxPositionDrift; }
    public float maxRotationDrift() { return maxRotationDrift; }
    public String startJson() { return "{\"x\":" + startX + ",\"y\":" + startY + ",\"z\":" + startZ + ",\"yaw\":" + startYaw + ",\"pitch\":" + startPitch + "}"; }

    private static float angleDistance(float a, float b) {
        return Math.abs((a - b + 540.0F) % 360.0F - 180.0F);
    }
    private static boolean finite(double x, double y, double z, float yaw, float pitch) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Float.isFinite(yaw) && Float.isFinite(pitch);
    }
}
