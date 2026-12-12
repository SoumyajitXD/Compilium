package me.jellysquid.mods.sodium.client.world.cloned;

import it.unimi.dsi.fastutil.longs.Long2ReferenceLinkedOpenHashMap;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;

class ClonedChunkSectionCacheTest {
    @Test
    void invalidatingColumnRemovesAllHeightsAndPreservesNeighbors() throws Exception {
        var cache = new ClonedChunkSectionCache(null);
        Field field = ClonedChunkSectionCache.class.getDeclaredField("positionToEntry");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var entries = (Long2ReferenceLinkedOpenHashMap<ClonedChunkSection>) field.get(cache);
        long below = SectionPos.asLong(-3, -100, 7);
        long inside = SectionPos.asLong(-3, 4, 7);
        long above = SectionPos.asLong(-3, 100, 7);
        long neighbor = SectionPos.asLong(-2, 4, 7);
        entries.put(below, null);
        entries.put(inside, null);
        entries.put(above, null);
        entries.put(neighbor, null);

        cache.invalidateColumn(-3, 7);
        assertFalse(entries.containsKey(below));
        assertFalse(entries.containsKey(inside));
        assertFalse(entries.containsKey(above));
        assertTrue(entries.containsKey(neighbor));
        cache.invalidateColumn(-3, 7);
        assertEquals(1, entries.size());
    }
}
