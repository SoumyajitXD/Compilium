package com.soumyajit.compilium.server;

import com.soumyajit.compilium.Compilium;
import com.soumyajit.compilium.config.ServerConfig;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Forge logical-server lifecycle and tick-timing listener.
 * <p>
 * Safe on both dedicated servers and integrated singleplayer servers: runs strictly
 * on the logical server thread, shares no mutable state with client rendering/CAIE,
 * and contains zero client/OpenGL/LWJGL references.
 */
public final class ServerLifecycleHandler {
    private static final ServerLifecycleHandler INSTANCE = new ServerLifecycleHandler();

    private final ServerCaieEngine engine;
    private final Supplier<ServerConfig.Snapshot> configSupplier;
    private final LongSupplier nanoClock;
    private final Consumer<String> infoLogger;
    private final Consumer<String> warnLogger;

    private long tickStartNanos;
    private boolean inTick;

    public ServerLifecycleHandler() {
        this(
                new ServerCaieEngine(),
                ServerConfig::snapshotOrDefaults,
                System::nanoTime,
                Compilium.LOGGER::info,
                Compilium.LOGGER::warn
        );
    }

    /** Testing constructor allowing injected engine, config snapshot, clock, and log sinks. */
    public ServerLifecycleHandler(
            ServerCaieEngine engine,
            Supplier<ServerConfig.Snapshot> configSupplier,
            LongSupplier nanoClock,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger
    ) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.infoLogger = Objects.requireNonNull(infoLogger, "infoLogger");
        this.warnLogger = Objects.requireNonNull(warnLogger, "warnLogger");
    }

    public static ServerLifecycleHandler instance() {
        return INSTANCE;
    }

    public static ServerCaieEngine engine() {
        return INSTANCE.engine;
    }

    public ServerCaieEngine getEngine() {
        return engine;
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        handleServerStarting();
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        handleServerStopped();
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event == null || event.phase == null) {
            return;
        }
        if (event.phase == TickEvent.Phase.START) {
            handleTickStart();
        } else if (event.phase == TickEvent.Phase.END) {
            handleTickEnd();
        }
    }

    /** Direct lifecycle hook (also exercised by unit tests without constructing Forge events). */
    public void handleServerStarting() {
        tickStartNanos = 0L;
        inTick = false;
        ServerConfig.Snapshot cfg = configSupplier.get();
        if (cfg == null) {
            cfg = ServerConfig.Snapshot.defaults();
        }
        engine.configure(
                cfg.serverDiagnosticsEnabled(),
                cfg.serverAdaptiveLearningEnabled(),
                cfg.serverTargetMspt(),
                cfg.serverSustainedOverloadTicks(),
                cfg.serverLogCooldownSeconds(),
                cfg.serverMemoryPressureRatio(),
                cfg.serverRecoveryTicks(),
                cfg.serverWarmupTicks()
        );
        engine.start();
    }

    /** Direct lifecycle hook (also exercised by unit tests without constructing Forge events). */
    public void handleServerStopped() {
        tickStartNanos = 0L;
        inTick = false;
        engine.stop();
    }

    /** Records logical server tick start timestamp using monotonic {@code nanoClock}. */
    public void handleTickStart() {
        if (!engine.isRunning() || !engine.isDiagnosticsEnabled()) {
            inTick = false;
            return;
        }
        tickStartNanos = nanoClock.getAsLong();
        inTick = true;
    }

    /** Computes elapsed server tick duration and forwards it to {@link ServerCaieEngine}. */
    public void handleTickEnd() {
        if (!inTick) {
            return;
        }
        long endNanos = nanoClock.getAsLong();
        long elapsedNanos = endNanos - tickStartNanos;
        inTick = false;
        if (elapsedNanos < 0L) {
            return;
        }
        double elapsedMs = elapsedNanos * 1.0e-6;
        ServerWorkloadState current = engine.onTick(elapsedMs);
        Consumer<String> sink = current.isOverloaded() ? warnLogger : infoLogger;
        engine.maybeLogDiagnostic(endNanos, sink);
    }

    public boolean isInTick() {
        return inTick;
    }
}
