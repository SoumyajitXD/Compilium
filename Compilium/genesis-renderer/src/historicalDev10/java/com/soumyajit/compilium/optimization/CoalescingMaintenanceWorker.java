package com.soumyajit.compilium.optimization;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * One background worker for replaceable Compilium maintenance snapshots.
 * A running task is never interrupted; at most one newer task is retained.
 * Tasks must be independent snapshots, not incremental operations. This class
 * must not be used for gameplay, rendering, or work requiring every update.
 */
public final class CoalescingMaintenanceWorker implements AutoCloseable {
    private static final long MAX_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(5);
    private final Object lock = new Object();
    private final Consumer<Throwable> onFailure;
    private final CompletableFuture<Void> terminated = new CompletableFuture<>();
    private Runnable pending;
    private boolean closing, flushRequested, hasCompleted;
    private long completedAt, minIntervalNanos;

    public CoalescingMaintenanceWorker(long minIntervalNanos, Consumer<Throwable> onFailure) {
        checkInterval(minIntervalNanos);
        this.minIntervalNanos = minIntervalNanos;
        this.onFailure = Objects.requireNonNull(onFailure);
        Thread worker = new Thread(this::run, "Compilium-maintenance");
        worker.setDaemon(true);
        worker.start();
    }

    /** Replaces an unstarted snapshot. Returns false after shutdown begins. */
    public boolean submit(Runnable snapshot) {
        Objects.requireNonNull(snapshot);
        synchronized (lock) {
            if (closing) return false;
            pending = snapshot;
            lock.notifyAll();
            return true;
        }
    }

    /** Adjusts the quiet interval between writes; does not delay a forced flush. */
    public void setMinimumIntervalNanos(long interval) {
        checkInterval(interval);
        synchronized (lock) { minIntervalNanos = interval; lock.notifyAll(); }
    }

    public long minimumIntervalNanos() { synchronized (lock) { return minIntervalNanos; } }

    /** Request pending work immediately without running it on the caller's thread. */
    public void requestFlush() {
        synchronized (lock) { flushRequested = true; lock.notifyAll(); }
    }

    /**
     * Initiates nonblocking shutdown and drains the last pending snapshot on the
     * worker. The returned future completes even when a task reports a failure;
     * failures are delivered to the failure handler.
     */
    public CompletableFuture<Void> closeAsync() {
        synchronized (lock) { closing = true; flushRequested = true; lock.notifyAll(); }
        return terminated;
    }

    /** Nonblocking; callers needing a durable shutdown may await closeAsync elsewhere. */
    @Override public void close() { closeAsync(); }

    private void run() {
        try {
            for (;;) {
                Runnable task;
                synchronized (lock) {
                    while (true) {
                        if (pending == null) {
                            flushRequested = false;
                            if (closing) return;
                            lock.wait();
                            continue;
                        }
                        long elapsed = hasCompleted ? System.nanoTime() - completedAt : Long.MAX_VALUE;
                        long remaining = minIntervalNanos - elapsed;
                        if (!closing && !flushRequested && hasCompleted && elapsed >= 0 && remaining > 0) {
                            TimeUnit.NANOSECONDS.timedWait(lock, remaining);
                            continue;
                        }
                        task = pending;
                        pending = null;
                        break;
                    }
                }
                try { task.run(); }
                catch (Throwable failure) {
                    try { onFailure.accept(failure); } catch (Throwable ignored) { /* worker remains usable */ }
                } finally {
                    synchronized (lock) {
                        hasCompleted = true;
                        completedAt = System.nanoTime();
                        if (pending == null) flushRequested = false;
                        lock.notifyAll();
                    }
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            terminated.completeExceptionally(interrupted);
        } finally {
            terminated.complete(null);
        }
    }

    private static void checkInterval(long interval) {
        if (interval < 0 || interval > MAX_INTERVAL_NANOS)
            throw new IllegalArgumentException("interval must be between zero and five minutes");
    }
}
