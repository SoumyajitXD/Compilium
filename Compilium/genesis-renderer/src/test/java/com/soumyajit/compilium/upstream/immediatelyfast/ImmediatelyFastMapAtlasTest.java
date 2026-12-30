package com.soumyajit.compilium.upstream.immediatelyfast;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ImmediatelyFastMapAtlasTest {
    @Test
    void validatesAtlasSizesAndMemoryAccounting() {
        assertTrue(MapAtlasPolicy.isValidAtlasSize(128));
        assertTrue(MapAtlasPolicy.isValidAtlasSize(1024));
        assertTrue(MapAtlasPolicy.isValidAtlasSize(2048));
        assertTrue(MapAtlasPolicy.isValidAtlasSize(4096));
        assertFalse(MapAtlasPolicy.isValidAtlasSize(64));
        assertFalse(MapAtlasPolicy.isValidAtlasSize(300));
        assertFalse(MapAtlasPolicy.isValidAtlasSize(8192));
        assertFalse(MapAtlasPolicy.isValidAtlasSize(0));

        assertEquals(64, MapAtlasPolicy.mapsPerAtlas(1024));
        assertEquals(1024, MapAtlasPolicy.mapsPerAtlas(4096));
        assertEquals(8L * 1024L * 1024L, MapAtlasPolicy.atlasBytesTotal(1024));
        assertEquals(128L * 1024L * 1024L, MapAtlasPolicy.atlasBytesTotal(4096));
    }

    @Test
    void gatesAtlasActivationOnFlagShadersThresholdAndMaxTextureSize() {
        assertTrue(MapAtlasPolicy.shouldUseAtlas(true, false, 4, 4096, 1024));
        assertFalse(MapAtlasPolicy.shouldUseAtlas(false, false, 16, 4096, 1024));
        assertFalse(MapAtlasPolicy.shouldUseAtlas(true, true, 16, 4096, 1024));
        assertFalse(MapAtlasPolicy.shouldUseAtlas(true, false, 3, 4096, 1024));
        assertFalse(MapAtlasPolicy.shouldUseAtlas(true, false, 16, 512, 1024));
        assertFalse(MapAtlasPolicy.shouldUseAtlas(true, false, 16, 4096, 300));
    }

    @Test
    void packsUnpacksAndRemapsUvCoordinates() {
        int packed = MapAtlasPolicy.packLocation(2, 5, 7);
        assertEquals(2, MapAtlasPolicy.unpackAtlasId(packed));
        assertEquals(5, MapAtlasPolicy.unpackSlotX(packed));
        assertEquals(7, MapAtlasPolicy.unpackSlotY(packed));
        assertEquals(5 * 128, MapAtlasPolicy.pixelX(packed));
        assertEquals(7 * 128, MapAtlasPolicy.pixelY(packed));

        assertEquals(-1, MapAtlasPolicy.unpackAtlasId(MapAtlasPolicy.INVALID_LOCATION));
        assertEquals(-1, MapAtlasPolicy.pixelX(MapAtlasPolicy.INVALID_LOCATION));
        assertEquals(-1, MapAtlasPolicy.pixelY(MapAtlasPolicy.INVALID_LOCATION));

        assertEquals(0.25f, MapAtlasPolicy.remapUv(0.0f, 256, 128, 1024));
        assertEquals(0.375f, MapAtlasPolicy.remapUv(1.0f, 256, 128, 1024));
        assertEquals(0.5f, MapAtlasPolicy.remapUv(0.5f, 256, 128, 1024));

        assertThrows(IllegalArgumentException.class, () -> MapAtlasPolicy.packLocation(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> MapAtlasPolicy.packLocation(0, 256, 0));
        assertThrows(IllegalArgumentException.class, () -> MapAtlasPolicy.remapUv(0.0f, 1000, 128, 1024));
    }

    @Test
    void allocatorHandlesRolloverIdempotencyCapacityBoundAndReloadClear() {
        var allocator = new MapAtlasPolicy.SlotAllocator(256, 2); // 2x2 = 4 per atlas, 8 max
        assertEquals(8, allocator.capacity());
        assertEquals(0, allocator.atlasCount());
        assertEquals(0, allocator.mapCount());

        int first = allocator.getOrAssign(100);
        assertEquals(first, allocator.getOrAssign(100));
        assertEquals(0, MapAtlasPolicy.unpackAtlasId(first));
        assertEquals(0, MapAtlasPolicy.unpackSlotX(first));
        assertEquals(0, MapAtlasPolicy.unpackSlotY(first));

        for (int i = 1; i < 4; i++) {
            int loc = allocator.getOrAssign(100 + i);
            assertEquals(0, MapAtlasPolicy.unpackAtlasId(loc));
        }
        assertEquals(1, allocator.atlasCount());

        int rolledOver = allocator.getOrAssign(200);
        assertEquals(1, MapAtlasPolicy.unpackAtlasId(rolledOver));
        assertEquals(0, MapAtlasPolicy.unpackSlotX(rolledOver));
        assertEquals(0, MapAtlasPolicy.unpackSlotY(rolledOver));
        assertEquals(2, allocator.atlasCount());

        for (int i = 1; i < 4; i++) {
            assertEquals(1, MapAtlasPolicy.unpackAtlasId(allocator.getOrAssign(200 + i)));
        }
        assertEquals(8, allocator.mapCount());
        assertEquals(MapAtlasPolicy.INVALID_LOCATION, allocator.getOrAssign(999));
        assertEquals(MapAtlasPolicy.INVALID_LOCATION, allocator.lookup(999));
        assertEquals(8, allocator.mapCount());

        allocator.clear();
        assertEquals(0, allocator.atlasCount());
        assertEquals(0, allocator.mapCount());
        assertEquals(MapAtlasPolicy.INVALID_LOCATION, allocator.lookup(100));
        assertEquals(0, MapAtlasPolicy.unpackAtlasId(allocator.getOrAssign(100)));
    }
}
