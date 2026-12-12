package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.optimization.CoalescingMaintenanceWorker;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Serializes complete, bounded learning snapshots away from the render thread. */
public final class LearningPersistence implements AutoCloseable {
    private final Path path;
    private final String fingerprint;
    private final CoalescingMaintenanceWorker worker;
    private final CompletableFuture<Map<String, AdaptiveController.Estimate>> loaded = new CompletableFuture<>();
    private final AtomicLong resetGeneration = new AtomicLong();
    private final Object ioLock = new Object();
    // Only a completed disk replacement counts as saved; submission alone does not.
    private volatile Map<String, AdaptiveController.Estimate> persisted;
    private volatile Map<String, AdaptiveController.Estimate> requested;

    public LearningPersistence(Path path, String fingerprint, Consumer<Throwable> onFailure) {
        this.path = path;
        this.fingerprint = fingerprint;
        this.worker = new CoalescingMaintenanceWorker(TimeUnit.SECONDS.toNanos(30), onFailure);
        worker.submit(() -> {
            try {
                Map<String, AdaptiveController.Estimate> data = LearningStore.load(path, fingerprint);
                persisted = data;
                requested = data;
                loaded.complete(data);
            } catch (IOException | RuntimeException ex) {
                loaded.completeExceptionally(ex);
                onFailure.accept(ex);
            }
        });
    }

    /** The controller must wait until loading completes before submitting a snapshot. */
    public CompletableFuture<Map<String, AdaptiveController.Estimate>> loaded() { return loaded; }

    /**
     * Marks a learning reset so any in-flight or queued async save from an earlier generation
     * is skipped rather than resurrecting cleared learning data.
     */
    public void markReset() {
        synchronized (ioLock) {
            resetGeneration.incrementAndGet();
            requested = Map.of();
        }
    }

    public long resetGeneration() {
        return resetGeneration.get();
    }

    public boolean save(Map<String, AdaptiveController.Estimate> values) {
        if (!loaded.isDone()) throw new IllegalStateException("learning load still pending");
        final long gen;
        final Map<String, AdaptiveController.Estimate> snapshot = Map.copyOf(values);
        synchronized (ioLock) {
            gen = resetGeneration.get();
            requested = snapshot;
        }
        return worker.submit(() -> {
            synchronized (ioLock) {
                if (resetGeneration.get() != gen) {
                    return;
                }
                try {
                    LearningStore.save(path, fingerprint, snapshot);
                    persisted = snapshot;
                } catch (IOException ex) {
                    throw new java.io.UncheckedIOException(ex);
                }
            }
        });
    }

    /** Includes both completed and queued state so failed writes are retried. */
    public boolean isSaved(Map<String, AdaptiveController.Estimate> snapshot) {
        return snapshot.equals(persisted) && snapshot.equals(requested);
    }

    /** Drain the most recent snapshot before stopping the daemon. */
    public CompletableFuture<Void> closeAsync() { return worker.closeAsync(); }
    @Override public void close() { worker.close(); }
}
