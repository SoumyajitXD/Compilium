package org.compilium.diagnostics;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CaptureRequestsTest {
    @Test void disabledNeverRequestsOrAdvancesOnReload() {
        var requests = new CaptureRequests(false);
        assertFalse(requests.take());
        assertFalse(requests.reload());
        assertEquals(0, requests.generation());
        assertFalse(requests.take());
    }

    @Test void reloadRearmsAndReportsAnUnobservedGeneration() {
        var requests = new CaptureRequests(true);
        assertTrue(requests.take());
        assertFalse(requests.take());
        assertFalse(requests.reload());
        assertTrue(requests.reload());
        assertEquals(2, requests.generation());
        assertTrue(requests.take());
        assertFalse(requests.take());
    }

    @Test void onlyOneThreadCanConsumeARequest() throws InterruptedException {
        var requests = new CaptureRequests(true);
        var start = new CountDownLatch(1);
        var success = new AtomicInteger();
        Runnable task = () -> {
            try { start.await(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); return; }
            if (requests.take()) success.incrementAndGet();
        };
        var a = new Thread(task); var b = new Thread(task);
        a.start(); b.start(); start.countDown(); a.join(); b.join();
        assertEquals(1, success.get());
    }
}
