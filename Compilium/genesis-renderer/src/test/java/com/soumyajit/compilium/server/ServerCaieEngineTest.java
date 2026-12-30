package com.soumyajit.compilium.server;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class ServerCaieEngineTest {
    private static ServerCaieEngine createEngine(double initialHeap) {
        AtomicReference<Double> heap = new AtomicReference<>(initialHeap);
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.10, 1, heap::get);
        ServerCaieEngine engine = new ServerCaieEngine(observer);
        engine.configure(true, true, 40.0, 20, 60, 0.85, 15, 10);
        return engine;
    }

    @Test
    void warmupTransitionsToStableAndTransientSpikeDoesNotTriggerSustainedPressure() {
        ServerCaieEngine engine = createEngine(0.35);
        assertEquals(ServerWorkloadState.STOPPED, engine.getState());

        engine.start();
        assertEquals(ServerWorkloadState.WARMING_UP, engine.getState());

        for (int i = 0; i < 9; i++) {
            assertEquals(ServerWorkloadState.WARMING_UP, engine.onTick(12.0));
        }
        assertEquals(ServerWorkloadState.STABLE, engine.onTick(12.0));

        // Single spike -> TRANSIENT_SPIKE, not SUSTAINED_PRESSURE
        assertEquals(ServerWorkloadState.TRANSIENT_SPIKE, engine.onTick(90.0));
        assertFalse(engine.getState().isOverloaded());

        // Returns to STABLE after spike hold ticks expire
        for (int i = 0; i < ServerCaieEngine.SPIKE_HOLD_TICKS; i++) {
            engine.onTick(12.0);
        }
        assertEquals(ServerWorkloadState.STABLE, engine.getState());
    }

    @Test
    void sustainedOverloadCriticalOverloadAndHysteresisRecovery() {
        ServerCaieEngine engine = createEngine(0.40);
        engine.start();

        for (int i = 0; i < 15; i++) {
            engine.onTick(15.0);
        }
        assertEquals(ServerWorkloadState.STABLE, engine.getState());

        // Sustained ticks at 44ms (>= 40ms target, < 50ms critical) -> SUSTAINED_PRESSURE
        for (int i = 0; i < 20; i++) {
            engine.onTick(44.0);
        }
        assertEquals(ServerWorkloadState.SUSTAINED_PRESSURE, engine.getState());

        // Escalate to CRITICAL_OVERLOAD with sustained 65ms ticks
        for (int i = 0; i < 40; i++) {
            engine.onTick(65.0);
        }
        assertEquals(ServerWorkloadState.CRITICAL_OVERLOAD, engine.getState());

        // Brief dip of 5 healthy ticks must NOT clear overload (hysteresis)
        for (int i = 0; i < 5; i++) {
            engine.onTick(10.0);
        }
        assertTrue(engine.getState().isOverloaded());

        // Sustained healthy ticks recover back to STABLE
        for (int i = 0; i < 80; i++) {
            engine.onTick(10.0);
        }
        assertEquals(ServerWorkloadState.STABLE, engine.getState());
    }

    @Test
    void memoryPressureDetectedWhenHeapExceedsThreshold() {
        AtomicReference<Double> heap = new AtomicReference<>(0.40);
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.10, 1, heap::get);
        ServerCaieEngine engine = new ServerCaieEngine(observer);
        engine.configure(true, true, 40.0, 20, 60, 0.85, 15, 10);
        engine.start();

        for (int i = 0; i < 12; i++) {
            engine.onTick(14.0);
        }
        assertEquals(ServerWorkloadState.STABLE, engine.getState());

        heap.set(0.88);
        assertEquals(ServerWorkloadState.MEMORY_PRESSURE, engine.onTick(14.0));
        ServerCaieEngine.DiagnosticSnapshot snap = engine.snapshot();
        assertTrue(snap.recommendation().toLowerCase().contains("heap"));
    }

    @Test
    void advisoryUpdaterIsGatedByAdaptiveLearningToggleAndConfidence() {
        AtomicInteger updaterCalls = new AtomicInteger();
        ServerCaieEngine engine = createEngine(0.30);
        engine.setAdvisoryUpdater((tickMs, ewma, spread, entityP, chunkP, heapRatio, out) -> {
            updaterCalls.incrementAndGet();
            out.fill(true, false, false, true, false, 48.0, 0.96, 5.0, 0.85, "ENTITY_HEAVY", 0.80);
            return true;
        });

        // Disabled adaptive learning must NOT invoke updater or expose advisory
        engine.configure(true, false, 40.0, 20, 60, 0.85, 15, 10);
        engine.start();
        for (int i = 0; i < 15; i++) {
            engine.onTick(41.0);
        }
        assertEquals(0, updaterCalls.get());
        assertFalse(engine.snapshot().advisoryAvailable());

        // Enabled adaptive learning with high-confidence advisory triggers SUSTAINED_PRESSURE
        engine.configure(true, true, 40.0, 20, 60, 0.85, 15, 10);
        engine.reset();
        for (int i = 0; i < 15; i++) {
            engine.onTick(41.0);
        }
        assertEquals(15, updaterCalls.get());
        assertEquals(ServerWorkloadState.SUSTAINED_PRESSURE, engine.getState());
        ServerCaieEngine.DiagnosticSnapshot snap = engine.snapshot();
        assertTrue(snap.advisoryAvailable());
        assertEquals("ENTITY_HEAVY", snap.advisoryCategory());
        assertTrue(snap.recommendation().toLowerCase().contains("entity"));

        // Low-confidence advisory must NOT force SUSTAINED_PRESSURE
        engine.reset();
        ServerAdvisory lowConf = ServerAdvisory.of(false, false, true, false, 48.0, 0.96, 5.0, 0.30, "ENTITY_HEAVY", 0.30);
        for (int i = 0; i < 15; i++) {
            engine.onTick(36.0, lowConf);
        }
        assertEquals(ServerWorkloadState.STABLE, engine.getState());
    }

    @Test
    void rateLimitedLoggingNeverSpamsDuringSustainedOverload() {
        ServerCaieEngine engine = createEngine(0.30);
        engine.configure(true, true, 40.0, 10, 60, 0.85, 15, 5);
        engine.start();

        List<String> logs = new ArrayList<>();
        long t0 = TimeUnit.SECONDS.toNanos(100);
        for (int i = 0; i < 20; i++) {
            engine.onTick(46.0);
            engine.maybeLogDiagnostic(t0 + TimeUnit.MILLISECONDS.toNanos(i * 50L), logs::add);
        }
        assertEquals(1, logs.size(), "Expected exactly 1 log within cooldown window");
        assertTrue(logs.get(0).contains("[Compilium Server]"));

        // Still inside 60s cooldown -> suppressed
        assertFalse(engine.maybeLogDiagnostic(t0 + TimeUnit.SECONDS.toNanos(30), logs::add));
        assertEquals(1, logs.size());

        // Past 60s cooldown -> allowed again
        assertTrue(engine.maybeLogDiagnostic(t0 + TimeUnit.SECONDS.toNanos(61), logs::add));
        assertEquals(2, logs.size());
    }

    @Test
    void lifecycleResetClearsStateAndInvokesResetCallback() {
        AtomicInteger resets = new AtomicInteger();
        ServerCaieEngine engine = createEngine(0.30);
        engine.setResetCallback(resets::incrementAndGet);

        engine.start();
        assertEquals(1, resets.get());
        for (int i = 0; i < 25; i++) {
            engine.onTick(48.0);
        }
        assertEquals(ServerWorkloadState.SUSTAINED_PRESSURE, engine.getState());

        engine.stop();
        assertEquals(2, resets.get());
        assertEquals(ServerWorkloadState.STOPPED, engine.getState());
        assertEquals(0L, engine.observer().getSampleCount());
        assertFalse(engine.isRunning());
    }
}
