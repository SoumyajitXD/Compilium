/*
 * Derived from FerriteCore (MIT), Copyright (c) 2020 malte0811.
 * See LICENSE-FerriteCore.txt. Adapted to a bounded weak canonicalization pool
 * that never retains model variant strings beyond the lifetime of their owners.
 */
package com.soumyajit.compilium.ferritecore;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

public final class VariantDeduplicator {
    private static final int MAX_ENTRIES = 8192;
    private static final Map<String, WeakReference<String>> CANONICAL = new WeakHashMap<>();

    private VariantDeduplicator() {
    }

    public static synchronized String canonicalize(String variant) {
        WeakReference<String> reference = CANONICAL.get(variant);
        String existing = reference == null ? null : reference.get();
        if (existing != null) {
            return existing;
        }
        // If the old key was cleared, insert the live key instead of updating
        // an entry whose weak key could disappear at the next GC.
        CANONICAL.remove(variant);
        if (CANONICAL.size() < MAX_ENTRIES) {
            CANONICAL.put(variant, new WeakReference<>(variant));
        }
        return variant;
    }

    public static synchronized int size() {
        return CANONICAL.size();
    }

    public static synchronized void clear() {
        CANONICAL.clear();
    }
}
