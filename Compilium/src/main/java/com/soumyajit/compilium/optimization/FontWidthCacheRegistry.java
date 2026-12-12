package com.soumyajit.compilium.optimization;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Tracks active FontWidthCache instances so all caches are invalidated on resource reload. */
public final class FontWidthCacheRegistry {
    private static final List<WeakReference<FontWidthCache>> CACHES = new ArrayList<>();

    private FontWidthCacheRegistry() { }

    public static synchronized FontWidthCache register(FontWidthCache cache) {
        CACHES.add(new WeakReference<>(cache));
        return cache;
    }

    public static synchronized void invalidateAll() {
        Iterator<WeakReference<FontWidthCache>> it = CACHES.iterator();
        while (it.hasNext()) {
            FontWidthCache cache = it.next().get();
            if (cache == null) {
                it.remove();
            } else {
                cache.invalidate();
            }
        }
    }
}
