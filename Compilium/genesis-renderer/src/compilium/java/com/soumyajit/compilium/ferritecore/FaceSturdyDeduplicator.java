/*
 * Derived from FerriteCore (MIT), Copyright (c) 2020 malte0811.
 * See LICENSE-FerriteCore.txt. Adapted to deduplicate only private, initialized
 * face-sturdiness arrays and bound the retained canonical set.
 */
package com.soumyajit.compilium.ferritecore;

import it.unimi.dsi.fastutil.booleans.BooleanArrays;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap;

import java.util.Map;

/** Canonicalize private cache arrays after vanilla has finished writing them. */
public final class FaceSturdyDeduplicator {
    private static final Map<boolean[], boolean[]> CANONICAL = new Object2ObjectOpenCustomHashMap<>(
            BooleanArrays.HASH_STRATEGY);
    private static final int MAX_ENTRIES = 4096;

    private FaceSturdyDeduplicator() {
    }

    public static synchronized boolean[] canonicalize(boolean[] initialized) {
        boolean[] existing = CANONICAL.get(initialized);
        if (existing != null) {
            return existing;
        }
        if (CANONICAL.size() < MAX_ENTRIES) {
            CANONICAL.put(initialized, initialized);
        }
        return initialized;
    }

    public static synchronized int size() {
        return CANONICAL.size();
    }

    public static synchronized void clear() {
        CANONICAL.clear();
    }
}
