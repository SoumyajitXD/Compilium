package com.soumyajit.compilium.caie;

import com.soumyajit.compilium.optimization.CoalescingMaintenanceWorker;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
    private volatile LearningStore.LoadStatus lastLoadStatus = LearningStore.LoadStatus.MISSING;
    private volatile boolean loadFailed;
    private volatile boolean quarantinedCorruptedFile;

    public LearningPersistence(Path path, String fingerprint, Consumer<Throwable> onFailure) {
        this.path = path;
        this.fingerprint = fingerprint;
        this.worker = new CoalescingMaintenanceWorker(TimeUnit.SECONDS.toNanos(30), onFailure);
        worker.submit(() -> {
            try {
                LearningStore.LoadResult result = LearningStore.loadDetailed(
                        path,
                        fingerprint,
                        LearningStore.DEFAULT_MODEL_VERSION,
                        LearningStore.DEFAULT_MAX_AGE_MILLIS,
                        System.currentTimeMillis()
                );
                lastLoadStatus = result.status();
                if (result.status() == LearningStore.LoadStatus.CORRUPTED) {
                    quarantineCorrupted(path);
                }
                Map<String, AdaptiveController.Estimate> data = result.data();
                persisted = data;
                requested = data;
                loaded.complete(data);
            } catch (IOException | RuntimeException ex) {
                loadFailed = true;
                loaded.completeExceptionally(ex);
                onFailure.accept(ex);
            }
        });
    }

    private void quarantineCorrupted(Path target) {
        try {
            if (Files.isRegularFile(target)) {
                Path quarantine = target.resolveSibling(target.getFileName() + ".corrupted." + System.currentTimeMillis());
                Files.move(target, quarantine, StandardCopyOption.REPLACE_EXISTING);
                quarantinedCorruptedFile = true;
            }
        } catch (IOException ignored) {
            // Best-effort quarantine; fallback to empty learning still proceeds.
        }
    }

    /** The controller must wait until loading completes before submitting a snapshot. */
    public CompletableFuture<Map<String, AdaptiveController.Estimate>> loaded() { return loaded; }

    public LearningStore.LoadStatus lastLoadStatus() { return lastLoadStatus; }
    public boolean loadFailed() { return loadFailed; }
    public boolean quarantinedCorruptedFile() { return quarantinedCorruptedFile; }

    /**
     * Marks a learning reset so any in-flight or queued async save from an earlier generation
     * is skipped rather than resurrecting cleared learning data.
     */
    public void markReset() {
        synchronized (ioLock) {
            resetGeneration.incrementAndGet();
            loadFailed = false;
            requested = Map.of();
        }
    }

    public long resetGeneration() {
        return resetGeneration.get();
    }

    public boolean save(Map<String, AdaptiveController.Estimate> values) {
        if (!loaded.isDone()) throw new IllegalStateException("learning load still pending");
        if (loadFailed) {
            // Do not overwrite potentially valid on-disk data after a transient load I/O failure.
            return false;
        }
        final long gen;
        final Map<String, AdaptiveController.Estimate> snapshot = Map.copyOf(values);
        synchronized (ioLock) {
            gen = resetGeneration.get();
            requested = snapshot;
        }
        return worker.submit(() -> {
            synchronized (ioLock) {
                if (resetGeneration.get() != gen || loadFailed) {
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
