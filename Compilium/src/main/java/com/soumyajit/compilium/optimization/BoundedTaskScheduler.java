package com.soumyajit.compilium.optimization;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Priority- and deadline-aware bounded background task scheduler backed by a single
 * daemon thread, suited for low-end 4C/8GB hardware. Supports key-based coalescing,
 * handle cancellation, backpressure eviction, and age-based starvation prevention.
 */
public final class BoundedTaskScheduler implements AutoCloseable {
    public static final int DEFAULT_MAX_QUEUE_SIZE = 32;
    private static final long LOW_TO_NORMAL_BOOST_NANOS = TimeUnit.SECONDS.toNanos(5);
    private static final long ANY_TO_HIGH_BOOST_NANOS = TimeUnit.SECONDS.toNanos(10);

    public enum Priority {
        HIGH,
        NORMAL,
        LOW
    }

    public record Stats(
            long executed,
            long dropped,
            long coalesced,
            long failed,
            long cancelled,
            int pending
    ) { }

    public final class TaskHandle {
        private ScheduledTask task;
        private final boolean accepted;
        private volatile boolean cancelled;
        private volatile boolean done;

        private TaskHandle(ScheduledTask task, boolean accepted) {
            this.task = task;
            this.accepted = accepted;
            if (!accepted) {
                this.cancelled = true;
                this.done = true;
            }
        }

        public boolean isAccepted() { return accepted; }
        public boolean isCancelled() { return cancelled; }
        public boolean isDone() { return done; }

        /** Attempts to cancel the task before execution begins. */
        public boolean cancel() {
            synchronized (lock) {
                if (done || cancelled || task == null) {
                    return false;
                }
                if (queue.remove(task)) {
                    if (task.taskKey != null) {
                        keyedTasks.remove(task.taskKey, task);
                    }
                    cancelled = true;
                    done = true;
                    cancelledCount++;
                    lock.notifyAll();
                    return true;
                }
                return false;
            }
        }

        private void markSuperseded() {
            cancelled = true;
            done = true;
        }

        private void markEvicted() {
            cancelled = true;
            done = true;
        }

        private void markFinished() {
            done = true;
        }
    }

    private static final class ScheduledTask {
        final long seq;
        final Priority priority;
        final String taskKey;
        final long enqueuedAtNanos;
        final long deadlineNanos; // <= 0 means no deadline
        Runnable action;
        TaskHandle handle;

        ScheduledTask(long seq, Priority priority, String taskKey, long enqueuedAtNanos,
                      long deadlineNanos, Runnable action) {
            this.seq = seq;
            this.priority = priority;
            this.taskKey = taskKey;
            this.enqueuedAtNanos = enqueuedAtNanos;
            this.deadlineNanos = deadlineNanos;
            this.action = action;
        }
    }

    private final Object lock = new Object();
    private final int maxQueueSize;
    private final Consumer<Throwable> onFailure;
    private final List<ScheduledTask> queue;
    private final Map<String, ScheduledTask> keyedTasks = new HashMap<>();
    private final CompletableFuture<Void> terminated = new CompletableFuture<>();

    private long nextSeq;
    private boolean closing;
    private long executedCount;
    private long droppedCount;
    private long coalescedCount;
    private long failedCount;
    private long cancelledCount;

    public BoundedTaskScheduler(Consumer<Throwable> onFailure) {
        this(DEFAULT_MAX_QUEUE_SIZE, onFailure);
    }

    public BoundedTaskScheduler(int maxQueueSize, Consumer<Throwable> onFailure) {
        if (maxQueueSize < 1 || maxQueueSize > 4096) {
            throw new IllegalArgumentException("maxQueueSize must be between 1 and 4096");
        }
        this.maxQueueSize = maxQueueSize;
        this.onFailure = Objects.requireNonNull(onFailure, "onFailure");
        this.queue = new ArrayList<>(Math.min(maxQueueSize, 64));
        Thread worker = new Thread(this::runLoop, "Compilium-bounded-scheduler");
        worker.setDaemon(true);
        worker.start();
    }

    public TaskHandle submit(Priority priority, String taskKey, Runnable action) {
        return submitWithDeadline(priority, taskKey, 0L, action);
    }

    public TaskHandle submit(Priority priority, String taskKey, long timeout, TimeUnit unit, Runnable action) {
        Objects.requireNonNull(unit, "unit");
        long deadline = timeout > 0 ? System.nanoTime() + unit.toNanos(timeout) : 0L;
        return submitWithDeadline(priority, taskKey, deadline, action);
    }

    private TaskHandle submitWithDeadline(Priority priority, String taskKey, long deadlineNanos, Runnable action) {
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(action, "action");
        long now = System.nanoTime();

        synchronized (lock) {
            if (closing) {
                droppedCount++;
                return new TaskHandle(null, false);
            }

            if (taskKey != null) {
                ScheduledTask existing = keyedTasks.get(taskKey);
                if (existing != null) {
                    // Replace existing queued task in-place to avoid duplicate buildup.
                    if (existing.handle != null) {
                        existing.handle.markSuperseded();
                    }
                    Priority mergedPriority = priority.ordinal() < existing.priority.ordinal() ? priority : existing.priority;
                    ScheduledTask replacement = new ScheduledTask(
                            existing.seq, mergedPriority, taskKey, existing.enqueuedAtNanos, deadlineNanos, action);
                    TaskHandle handle = new TaskHandle(replacement, true);
                    replacement.handle = handle;
                    int idx = queue.indexOf(existing);
                    if (idx >= 0) {
                        queue.set(idx, replacement);
                    } else {
                        queue.add(replacement);
                    }
                    keyedTasks.put(taskKey, replacement);
                    coalescedCount++;
                    lock.notifyAll();
                    return handle;
                }
            }

            if (queue.size() >= maxQueueSize) {
                ScheduledTask victim = findEvictionVictim(now);
                if (victim == null || priority.ordinal() > victim.priority.ordinal()) {
                    droppedCount++;
                    return new TaskHandle(null, false);
                }
                queue.remove(victim);
                if (victim.taskKey != null) {
                    keyedTasks.remove(victim.taskKey, victim);
                }
                if (victim.handle != null) {
                    victim.handle.markEvicted();
                }
                droppedCount++;
            }

            ScheduledTask task = new ScheduledTask(nextSeq++, priority, taskKey, now, deadlineNanos, action);
            TaskHandle handle = new TaskHandle(task, true);
            task.handle = handle;
            queue.add(task);
            if (taskKey != null) {
                keyedTasks.put(taskKey, task);
            }
            lock.notifyAll();
            return handle;
        }
    }

    public Stats stats() {
        synchronized (lock) {
            return new Stats(executedCount, droppedCount, coalescedCount, failedCount, cancelledCount, queue.size());
        }
    }

    public long executedCount() { synchronized (lock) { return executedCount; } }
    public long droppedCount() { synchronized (lock) { return droppedCount; } }
    public long coalescedCount() { synchronized (lock) { return coalescedCount; } }
    public long failedCount() { synchronized (lock) { return failedCount; } }
    public long cancelledCount() { synchronized (lock) { return cancelledCount; } }
    public int pendingCount() { synchronized (lock) { return queue.size(); } }

    public CompletableFuture<Void> closeAsync() {
        synchronized (lock) {
            closing = true;
            lock.notifyAll();
        }
        return terminated;
    }

    @Override
    public void close() {
        closeAsync();
    }

    private void runLoop() {
        try {
            for (;;) {
                ScheduledTask nextTask;
                synchronized (lock) {
                    while (queue.isEmpty()) {
                        if (closing) {
                            return;
                        }
                        lock.wait();
                    }
                    nextTask = dequeueBest(System.nanoTime());
                    if (nextTask == null) {
                        continue;
                    }
                }

                try {
                    nextTask.action.run();
                    synchronized (lock) {
                        executedCount++;
                    }
                } catch (Throwable failure) {
                    synchronized (lock) {
                        failedCount++;
                    }
                    try {
                        onFailure.accept(failure);
                    } catch (Throwable ignored) {
                        // Keep scheduler alive even if failure handler throws.
                    }
                } finally {
                    if (nextTask.handle != null) {
                        nextTask.handle.markFinished();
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

    private ScheduledTask dequeueBest(long now) {
        int bestIdx = -1;
        ScheduledTask best = null;
        int bestRank = Integer.MAX_VALUE;

        for (int i = 0; i < queue.size(); i++) {
            ScheduledTask candidate = queue.get(i);
            int rank = effectivePriorityRank(candidate, now);
            if (best == null || isHigherPrecedence(candidate, rank, best, bestRank)) {
                best = candidate;
                bestIdx = i;
                bestRank = rank;
            }
        }
        if (bestIdx < 0) {
            return null;
        }
        queue.remove(bestIdx);
        if (best.taskKey != null) {
            keyedTasks.remove(best.taskKey, best);
        }
        if (best.deadlineNanos > 0L && now - best.deadlineNanos > 0L) {
            if (best.handle != null) {
                best.handle.markEvicted();
            }
            droppedCount++;
            return null;
        }
        return best;
    }

    private ScheduledTask findEvictionVictim(long now) {
        ScheduledTask victim = null;
        int worstRank = -1;
        for (ScheduledTask candidate : queue) {
            int rank = effectivePriorityRank(candidate, now);
            if (victim == null || rank > worstRank || (rank == worstRank && candidate.seq < victim.seq)) {
                victim = candidate;
                worstRank = rank;
            }
        }
        return victim;
    }

    private static int effectivePriorityRank(ScheduledTask task, long now) {
        long age = Math.max(0L, now - task.enqueuedAtNanos);
        if (age >= ANY_TO_HIGH_BOOST_NANOS) {
            return Priority.HIGH.ordinal();
        }
        if (task.priority == Priority.LOW && age >= LOW_TO_NORMAL_BOOST_NANOS) {
            return Priority.NORMAL.ordinal();
        }
        return task.priority.ordinal();
    }

    private static boolean isHigherPrecedence(ScheduledTask a, int aRank, ScheduledTask b, int bRank) {
        if (aRank != bRank) {
            return aRank < bRank;
        }
        boolean aHasDeadline = a.deadlineNanos > 0L;
        boolean bHasDeadline = b.deadlineNanos > 0L;
        if (aHasDeadline != bHasDeadline) {
            return aHasDeadline;
        }
        if (aHasDeadline && a.deadlineNanos != b.deadlineNanos) {
            return a.deadlineNanos < b.deadlineNanos;
        }
        return a.seq < b.seq;
    }
}
