package com.soumyajit.compilium.server;

/**
 * High-level runtime workload state for the logical Minecraft server thread.
 * Completely independent from client frame-time / rendering states.
 */
public enum ServerWorkloadState {
    /** Server is not currently running or has stopped cleanly. */
    STOPPED,
    /** Initial observation window before rolling statistics stabilize. */
    WARMING_UP,
    /** Server ticks are comfortably within budget and heap usage is healthy. */
    STABLE,
    /** Isolated or brief tick spike; not sustained enough to indicate chronic overload. */
    TRANSIENT_SPIKE,
    /** Sustained tick pressure approaching or exceeding the configured MSPT target. */
    SUSTAINED_PRESSURE,
    /** Java heap utilization is elevated, increasing GC-pause risk. */
    MEMORY_PRESSURE,
    /** Sustained severe overload where estimated TPS is critically degraded. */
    CRITICAL_OVERLOAD;

    public boolean isOverloaded() {
        return this == SUSTAINED_PRESSURE || this == MEMORY_PRESSURE || this == CRITICAL_OVERLOAD;
    }

    public boolean isHealthy() {
        return this == STABLE;
    }
}
