package org.compilium.diagnostics;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Coalesces capture requests without touching OpenGL or depending on Minecraft. */
final class CaptureRequests {
    private final boolean enabled;
    private final AtomicBoolean pending;
    private final AtomicInteger generation = new AtomicInteger();

    CaptureRequests(boolean enabled) {
        this.enabled = enabled;
        this.pending = new AtomicBoolean(enabled);
    }

    boolean reload() {
        if (!enabled) return false;
        generation.incrementAndGet();
        return pending.getAndSet(true);
    }

    boolean take() {
        return enabled && pending.compareAndSet(true, false);
    }

    boolean hasPending() {
        return enabled && pending.get();
    }

    int generation() { return generation.get(); }
}
