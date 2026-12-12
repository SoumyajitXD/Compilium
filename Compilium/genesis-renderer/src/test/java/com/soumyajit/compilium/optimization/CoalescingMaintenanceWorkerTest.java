package com.soumyajit.compilium.optimization;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class CoalescingMaintenanceWorkerTest {
    @Test void replacesPendingSnapshotAndDrainsOnWorkerAtClose() throws Exception {
        List<Integer> seen = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<String> thread = new AtomicReference<>();
        CoalescingMaintenanceWorker worker = new CoalescingMaintenanceWorker(TimeUnit.MINUTES.toNanos(1), failure::set);
        String caller = Thread.currentThread().getName();
        worker.submit(() -> {
            thread.set(Thread.currentThread().getName());
            seen.add(1); entered.countDown();
            try { assertTrue(release.await(5, TimeUnit.SECONDS)); } catch (InterruptedException e) { throw new AssertionError(e); }
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        worker.submit(() -> seen.add(2));
        worker.submit(() -> seen.add(3));
        var done = worker.closeAsync();
        assertFalse(worker.submit(() -> seen.add(4)));
        release.countDown();
        done.get(5, TimeUnit.SECONDS);
        assertNull(failure.get());
        assertNotEquals(caller, thread.get());
        assertEquals(List.of(1, 3), seen);
    }

    @Test void flushBypassesDelayAndRecoversAfterFailure() throws Exception {
        CountDownLatch first = new CountDownLatch(1), second = new CountDownLatch(1);
        AtomicInteger errors = new AtomicInteger();
        CoalescingMaintenanceWorker worker = new CoalescingMaintenanceWorker(TimeUnit.MINUTES.toNanos(1), error -> errors.incrementAndGet());
        worker.submit(() -> { first.countDown(); throw new IllegalStateException(); });
        assertTrue(first.await(5, TimeUnit.SECONDS));
        // A task submitted while the first is finishing remains bounded and is flushed.
        worker.submit(second::countDown);
        worker.requestFlush();
        assertTrue(second.await(5, TimeUnit.SECONDS));
        worker.closeAsync().get(5, TimeUnit.SECONDS);
        assertEquals(1, errors.get());
    }

    @Test void rejectsUnboundedOrNegativeIntervals() {
        assertThrows(IllegalArgumentException.class, () -> new CoalescingMaintenanceWorker(-1, x -> {}));
        assertThrows(IllegalArgumentException.class, () -> new CoalescingMaintenanceWorker(TimeUnit.MINUTES.toNanos(6), x -> {}));
    }

    @Test void changingIntervalCanReleasePendingSnapshot() throws Exception {
        CountDownLatch first = new CountDownLatch(1), second = new CountDownLatch(1);
        CoalescingMaintenanceWorker worker = new CoalescingMaintenanceWorker(TimeUnit.MINUTES.toNanos(1), x -> {});
        worker.submit(first::countDown);
        assertTrue(first.await(5, TimeUnit.SECONDS));
        worker.submit(second::countDown);
        worker.setMinimumIntervalNanos(0);
        assertTrue(second.await(5, TimeUnit.SECONDS));
        worker.closeAsync().get(5, TimeUnit.SECONDS);
    }
}
