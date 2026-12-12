package io.compilium.benchmarkrecorder;

/** Measurement-window endpoints and largest observed displacement, sampled on client ticks. */
final class MotionEvidence {
    private int samples;
    private double startX, startY, startZ, endX, endY, endZ, maxDistanceSquared;
    private float startYaw, startPitch, endYaw, endPitch, maxYawDelta, maxPitchDelta;

    void sample(double x, double y, double z, float yaw, float pitch) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            return;
        }
        if (samples++ == 0) {
            startX = x; startY = y; startZ = z; startYaw = yaw; startPitch = pitch;
        }
        endX = x; endY = y; endZ = z; endYaw = yaw; endPitch = pitch;
        double dx = x - startX, dy = y - startY, dz = z - startZ;
        maxDistanceSquared = Math.max(maxDistanceSquared, dx * dx + dy * dy + dz * dz);
        float yawDelta = Math.abs((yaw - startYaw) % 360.0F);
        maxYawDelta = Math.max(maxYawDelta, Math.min(yawDelta, 360.0F - yawDelta));
        maxPitchDelta = Math.max(maxPitchDelta, Math.abs(pitch - startPitch));
    }

    int samples() { return samples; }
    double maxDistance() { return Math.sqrt(maxDistanceSquared); }
    float maxYawDelta() { return maxYawDelta; }
    String json() {
        return "{\"samples\":" + samples + ",\"start\":[" + startX + "," + startY + "," + startZ + "," + startYaw + "," + startPitch +
            "],\"end\":[" + endX + "," + endY + "," + endZ + "," + endYaw + "," + endPitch +
            "],\"maxDisplacementBlocks\":" + maxDistance() + ",\"maxYawDeltaDegrees\":" + maxYawDelta +
            ",\"maxPitchDeltaDegrees\":" + maxPitchDelta + "}";
    }
}
