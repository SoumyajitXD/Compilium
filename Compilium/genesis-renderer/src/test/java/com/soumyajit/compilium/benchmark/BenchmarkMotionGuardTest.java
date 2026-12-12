package com.soumyajit.compilium.benchmark;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BenchmarkMotionGuardTest {
    @Test void stationaryViewIsValid() {
        BenchmarkMotionGuard guard = BenchmarkMotionGuard.capture(0.5D, 64.0D, 0.5D, 0.0F, 0.0F);
        guard.observe(0.505D, 64.0D, 0.5D, 0.05F, 0.0F);
        assertFalse(guard.moved());
    }

    @Test void positionOrRotationMovementInvalidatesTrial() {
        BenchmarkMotionGuard position = BenchmarkMotionGuard.capture(0, 64, 0, 0, 0);
        position.observe(0.02D, 64, 0, 0, 0);
        assertTrue(position.moved());
        BenchmarkMotionGuard rotation = BenchmarkMotionGuard.capture(0, 64, 0, 359.95F, 0);
        rotation.observe(0, 64, 0, 0.15F, 0);
        assertTrue(rotation.moved());
    }
}
