package com.soumyajit.compilium.caie;

/**
 * Movement-aware observation window evaluator.
 * Replaces dev.5's rigid stationary-only gate with continuous camera motion intensity
 * and confidence weighting, permitting trials during ordinary gameplay while rejecting
 * teleports, world transitions, and extreme camera whips.
 */
public final class MovementAwareObserver {
    public enum MotionBucket {
        STATIONARY(1.0),
        GENTLE_MOTION(0.85),
        ACTIVE_MOTION(0.60),
        EXTREME_MOTION(0.0);

        private final double confidenceWeight;

        MotionBucket(double confidenceWeight) {
            this.confidenceWeight = confidenceWeight;
        }

        public double confidenceWeight() { return confidenceWeight; }
    }

    public record Assessment(
            MotionBucket bucket,
            double intensity,
            double confidenceWeight,
            boolean usableForObservation,
            String reason
    ) { }

    private MovementAwareObserver() { }

    /**
     * Evaluates motion over a completed window of duration {@code durationSeconds}.
     */
    public static Assessment assess(
            double distanceMoved,
            double yawDeltaDeg,
            double pitchDeltaDeg,
            double durationSeconds,
            double maxAllowedIntensity
    ) {
        if (!Double.isFinite(distanceMoved) || !Double.isFinite(yawDeltaDeg)
                || !Double.isFinite(pitchDeltaDeg) || !Double.isFinite(durationSeconds)
                || durationSeconds <= 0.05) {
            return new Assessment(MotionBucket.EXTREME_MOTION, 1.0, 0.0, false, "invalid window kinematics");
        }
        double speed = distanceMoved / durationSeconds;
        double angularSpeed = (Math.abs(yawDeltaDeg) + Math.abs(pitchDeltaDeg)) / durationSeconds;
        // Teleport or respawn guard (> 40 blocks/sec).
        if (speed > 40.0) {
            return new Assessment(MotionBucket.EXTREME_MOTION, 1.0, 0.0, false, "teleport or rapid displacement");
        }
        double normalized = Math.min(1.0, Math.max(speed / 12.0, angularSpeed / 180.0));
        MotionBucket bucket;
        double confidence;
        if (normalized < 0.03) {
            bucket = MotionBucket.STATIONARY;
            confidence = 1.0;
        } else if (normalized < 0.30) {
            bucket = MotionBucket.GENTLE_MOTION;
            // Smoothly interpolates confidence in [0.85, 1.0] across gentle walking/looking.
            confidence = 0.85 + 0.15 * (1.0 - normalized / 0.30);
        } else if (normalized < 0.65) {
            bucket = MotionBucket.ACTIVE_MOTION;
            confidence = MotionBucket.ACTIVE_MOTION.confidenceWeight();
        } else {
            bucket = MotionBucket.EXTREME_MOTION;
            confidence = 0.0;
        }

        boolean usable = bucket != MotionBucket.EXTREME_MOTION && normalized <= maxAllowedIntensity;
        String reason = usable ? "comparable motion (" + bucket.name().toLowerCase() + ")" : "motion exceeds profile tolerance";
        return new Assessment(bucket, normalized, usable ? confidence : 0.0, usable, reason);
    }

    /**
     * Context-aware assessment that also guards against world/dimension transitions
     * and scales displacement slightly when riding an entity.
     */
    public static Assessment assessWithContext(
            double distanceMoved,
            double yawDeltaDeg,
            double pitchDeltaDeg,
            double durationSeconds,
            double maxAllowedIntensity,
            boolean worldTransitioning,
            boolean ridingEntity
    ) {
        if (worldTransitioning) {
            return new Assessment(MotionBucket.EXTREME_MOTION, 1.0, 0.0, false, "world or dimension transition");
        }
        double effectiveDistance = ridingEntity ? distanceMoved * 0.75 : distanceMoved;
        return assess(effectiveDistance, yawDeltaDeg, pitchDeltaDeg, durationSeconds, maxAllowedIntensity);
    }
}
