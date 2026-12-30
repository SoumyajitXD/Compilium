package com.soumyajit.compilium.optimization;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bounded, zero-allocation-on-hit open-addressed cache for Font.width(String).
 * Thread-confined to the render thread (guarded in {@code FontWidthMixin}) and invalidated
 * on resource manager reload or font rename updates.
 * Only caches immutable Strings up to MAX_LENGTH characters.
 */
public final class FontWidthCache {
    public static final int CAPACITY = 512;
    public static final int MAX_LENGTH = 128;
    private static final int MASK = CAPACITY - 1;
    private static volatile boolean enabled;

    private final String[] keys = new String[CAPACITY];
    private final int[] widths = new int[CAPACITY];
    private final boolean[] occupied = new boolean[CAPACITY];
    private final AtomicBoolean pendingInvalidate = new AtomicBoolean();
    private Thread ownerThread;
    private boolean lastCallWasHit;
    private long hits;
    private long misses;

    public static void setEnabled(boolean value) { enabled = value; }
    public static boolean isEnabled() { return enabled; }

    /** Returns cached width, or -1 on miss / ineligible string / disabled. */
    public int get(String text) {
        if (!enabled || !isOwnerThread()) {
            lastCallWasHit = false;
            return -1;
        }
        flushPendingInvalidate();
        if (text == null || text.length() > MAX_LENGTH) {
            lastCallWasHit = false;
            return -1;
        }
        int slot = slot(text);
        if (occupied[slot] && text.equals(keys[slot])) {
            hits++;
            lastCallWasHit = true;
            return widths[slot];
        }
        int second = (slot + 1) & MASK;
        if (occupied[second] && text.equals(keys[second])) {
            hits++;
            lastCallWasHit = true;
            return widths[second];
        }
        misses++;
        lastCallWasHit = false;
        return -1;
    }

    /** Consumes the hit flag from the preceding {@link #get(String)} call so {@code @Inject(RETURN)} skips redundant puts. */
    public boolean consumeHitFlag() {
        if (!lastCallWasHit) {
            return false;
        }
        lastCallWasHit = false;
        return true;
    }

    public void put(String text, int width) {
        if (!enabled || !isOwnerThread()) {
            return;
        }
        flushPendingInvalidate();
        if (text == null || text.length() > MAX_LENGTH || width < 0) {
            return;
        }
        int slot = slot(text);
        if (!occupied[slot] || text.equals(keys[slot])) {
            keys[slot] = text;
            widths[slot] = width;
            occupied[slot] = true;
            return;
        }
        int second = (slot + 1) & MASK;
        keys[second] = text;
        widths[second] = width;
        occupied[second] = true;
    }

    /**
     * Invalidates all cached widths. Safe to call from any thread: defers array clearing
     * until the next render-thread access.
     */
    public void invalidate() {
        pendingInvalidate.set(true);
    }

    private boolean isOwnerThread() {
        Thread current = Thread.currentThread();
        Thread owner = ownerThread;
        if (owner == null) {
            ownerThread = current;
            return true;
        }
        return owner == current;
    }

    private void flushPendingInvalidate() {
        // Avoid an atomic read-modify-write on every width lookup when no reload is pending.
        if (pendingInvalidate.get() && pendingInvalidate.getAndSet(false)) {
            clearArrays();
            lastCallWasHit = false;
        }
    }

    private void clearArrays() {
        Arrays.fill(keys, null);
        Arrays.fill(occupied, false);
    }

    private static int slot(String text) {
        int h = text.hashCode();
        h ^= (h >>> 16);
        return h & MASK;
    }

    public long hits() { return hits; }
    public long misses() { return misses; }
    public void resetStats() { hits = 0; misses = 0; }
}
