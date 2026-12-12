package com.soumyajit.compilium.optimization;

import java.util.IdentityHashMap;
import java.util.function.Function;

/**
 * Render-thread-confined cache mapping ParticleType<?> directly to its resolved ParticleProvider<?>,
 * bypassing BuiltInRegistries.PARTICLE_TYPE.getKey(type) and ResourceLocation map lookups on every particle spawn.
 */
public final class ParticleProviderOptimizer<T, P> {
    public static final Object MISSING = new Object();
    private static volatile boolean enabled;

    private final IdentityHashMap<T, Object> cache = new IdentityHashMap<>(64);
    private T lastType;
    private Object lastEntry;
    private long hits;
    private long misses;

    public static void setEnabled(boolean value) { enabled = value; }
    public static boolean isEnabled() { return enabled; }

    /**
     * Zero-allocation fast lookup for {@code type}. Returns {@code null} on cache miss,
     * {@link #MISSING} if cached as absent, or the cached {@code P} provider.
     */
    public Object getFast(T type) {
        if (!enabled || type == null) {
            return null;
        }
        if (type == lastType && lastEntry != null) {
            hits++;
            return lastEntry;
        }
        Object cached = cache.get(type);
        if (cached != null) {
            lastType = type;
            lastEntry = cached;
            hits++;
            return cached;
        }
        misses++;
        return null;
    }

    /** Inserts {@code type -> provider} (or {@link #MISSING} when null) into the cache and MRU slot. */
    public void putFast(T type, P provider) {
        if (!enabled || type == null) {
            return;
        }
        Object entry = provider == null ? MISSING : provider;
        cache.put(type, entry);
        lastType = type;
        lastEntry = entry;
    }

    /**
     * Resolves a provider for {@code type} via the 1-entry MRU slot and IdentityHashMap,
     * falling back to {@code resolver} on cache miss. Caches missing (null) providers via sentinel.
     */
    @SuppressWarnings("unchecked")
    public P getOrResolve(T type, Function<T, P> resolver) {
        if (!enabled || type == null) {
            return resolver.apply(type);
        }
        if (type == lastType && lastEntry != null) {
            hits++;
            return lastEntry == MISSING ? null : (P) lastEntry;
        }
        Object cached = cache.get(type);
        if (cached != null) {
            lastType = type;
            lastEntry = cached;
            hits++;
            return cached == MISSING ? null : (P) cached;
        }
        misses++;
        P resolved = resolver.apply(type);
        Object entry = resolved == null ? MISSING : resolved;
        cache.put(type, entry);
        lastType = type;
        lastEntry = entry;
        return resolved;
    }

    /** Clears all cached provider mappings when particle providers are registered or reloaded. */
    public void invalidate() {
        cache.clear();
        lastType = null;
        lastEntry = null;
    }

    public long hits() { return hits; }
    public long misses() { return misses; }
    public int size() { return cache.size(); }

    public void resetStats() {
        hits = 0;
        misses = 0;
    }
}
