/*
 * This file is part of ImmediatelyFast - https://github.com/RaphiMC/ImmediatelyFast
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
// Modified for Compilium 1.1.0-dev.3: bounded, zero-Reflect, Oculus-aware policy and slot allocator for map atlas generation.
package com.soumyajit.compilium.upstream.immediatelyfast;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure policy and bounded slot allocator for ImmediatelyFast-derived map atlas generation.
 *
 * <p>Unlike upstream ImmediatelyFast (which eagerly allocates a 4096x4096 RGBA atlas = 64 MiB
 * native + 64 MiB GPU = 128 MiB per atlas for even a single map), this policy defaults to a
 * 1024x1024 atlas (8 MiB total, 64 maps), gates activation behind a lazy map-count threshold,
 * bounds the number of atlases, and vetoes activation under shader mods (Oculus/Iris) until
 * validated with a live GPU fixture.
 */
public final class MapAtlasPolicy {
    public static final int MAP_SIZE = 128;
    public static final int DEFAULT_ATLAS_SIZE = 1024;
    public static final int MAX_ATLAS_SIZE = 4096;
    public static final int MIN_MAPS_BEFORE_ATLAS = 4;
    public static final int MAX_ATLASES = 4;
    public static final int INVALID_LOCATION = -1;

    private MapAtlasPolicy() {
    }

    public static boolean isValidAtlasSize(int atlasSize) {
        return atlasSize >= MAP_SIZE
                && atlasSize <= MAX_ATLAS_SIZE
                && (atlasSize & (atlasSize - 1)) == 0
                && (atlasSize % MAP_SIZE) == 0;
    }

    public static int mapsPerRow(int atlasSize) {
        if (!isValidAtlasSize(atlasSize)) {
            throw new IllegalArgumentException("Invalid map atlas size: " + atlasSize);
        }
        return atlasSize / MAP_SIZE;
    }

    public static int mapsPerAtlas(int atlasSize) {
        int perRow = mapsPerRow(atlasSize);
        return perRow * perRow;
    }

    /** Estimated combined native (NativeImage) + GPU (OpenGL texture) RGBA8 bytes for one atlas. */
    public static long atlasBytesTotal(int atlasSize) {
        if (!isValidAtlasSize(atlasSize)) {
            throw new IllegalArgumentException("Invalid map atlas size: " + atlasSize);
        }
        long imageBytes = (long) atlasSize * (long) atlasSize * 4L;
        return imageBytes * 2L;
    }

    public static boolean shouldUseAtlas(boolean enabled, boolean shaderModActive, int mapCount,
                                         int glMaxTextureSize, int atlasSize) {
        return enabled
                && !shaderModActive
                && isValidAtlasSize(atlasSize)
                && glMaxTextureSize >= atlasSize
                && mapCount >= MIN_MAPS_BEFORE_ATLAS;
    }

    public static int packLocation(int atlasId, int slotX, int slotY) {
        if (atlasId < 0 || atlasId > 0x7FFF) {
            throw new IllegalArgumentException("Atlas id out of range [0, 32767]: " + atlasId);
        }
        if (slotX < 0 || slotX > 0xFF || slotY < 0 || slotY > 0xFF) {
            throw new IllegalArgumentException("Atlas slot out of range [0, 255]: (" + slotX + ", " + slotY + ")");
        }
        return (atlasId << 16) | (slotX << 8) | slotY;
    }

    public static int unpackAtlasId(int packedLocation) {
        return packedLocation == INVALID_LOCATION ? -1 : (packedLocation >>> 16) & 0x7FFF;
    }

    public static int unpackSlotX(int packedLocation) {
        return packedLocation == INVALID_LOCATION ? -1 : (packedLocation >>> 8) & 0xFF;
    }

    public static int unpackSlotY(int packedLocation) {
        return packedLocation == INVALID_LOCATION ? -1 : packedLocation & 0xFF;
    }

    public static int pixelX(int packedLocation) {
        int slotX = unpackSlotX(packedLocation);
        return slotX < 0 ? -1 : slotX * MAP_SIZE;
    }

    public static int pixelY(int packedLocation) {
        int slotY = unpackSlotY(packedLocation);
        return slotY < 0 ? -1 : slotY * MAP_SIZE;
    }

    /**
     * Remaps a unit quad UV coordinate (0.0f or 1.0f) into an atlas sub-rect.
     * Non-unit coordinates are returned unchanged.
     */
    public static float remapUv(float uv, int pixelOffset, int mapSize, int atlasSize) {
        if (!isValidAtlasSize(atlasSize) || mapSize <= 0 || pixelOffset < 0 || pixelOffset + mapSize > atlasSize) {
            throw new IllegalArgumentException("Invalid atlas UV parameters");
        }
        if (uv == 0.0f) {
            return (float) pixelOffset / (float) atlasSize;
        }
        if (uv == 1.0f) {
            return (float) (pixelOffset + mapSize) / (float) atlasSize;
        }
        return uv;
    }

    /**
     * Bounded, render-thread-confined allocator mapping Minecraft map IDs to packed atlas slots.
     * Calling {@link #clear()} resets all state on world leave or resource reload.
     */
    public static final class SlotAllocator {
        private final int atlasSize;
        private final int perRow;
        private final int perAtlas;
        private final int maxAtlases;
        private final int[] atlasUsage;
        private final Map<Integer, Integer> mapToLocation = new HashMap<>();
        private int activeAtlases;

        public SlotAllocator() {
            this(DEFAULT_ATLAS_SIZE, MAX_ATLASES);
        }

        public SlotAllocator(int atlasSize, int maxAtlases) {
            this.perRow = mapsPerRow(atlasSize);
            this.atlasSize = atlasSize;
            this.perAtlas = this.perRow * this.perRow;
            if (maxAtlases <= 0 || maxAtlases > 0x7FFF) {
                throw new IllegalArgumentException("maxAtlases out of range [1, 32767]: " + maxAtlases);
            }
            this.maxAtlases = maxAtlases;
            this.atlasUsage = new int[maxAtlases];
        }

        public int atlasSize() {
            return atlasSize;
        }

        public int atlasCount() {
            return activeAtlases;
        }

        public int mapCount() {
            return mapToLocation.size();
        }

        public int capacity() {
            return perAtlas * maxAtlases;
        }

        public int lookup(int mapId) {
            Integer existing = mapToLocation.get(mapId);
            return existing != null ? existing : INVALID_LOCATION;
        }

        /**
         * Returns the existing packed slot for {@code mapId}, or allocates the next free slot.
         * Returns {@link #INVALID_LOCATION} when all bounded atlases are full so callers fall
         * back to vanilla per-map DynamicTextures without throwing or leaking VRAM.
         */
        public int getOrAssign(int mapId) {
            Integer existing = mapToLocation.get(mapId);
            if (existing != null) {
                return existing;
            }
            for (int atlasId = 0; atlasId < activeAtlases; atlasId++) {
                int used = atlasUsage[atlasId];
                if (used < perAtlas) {
                    return assign(mapId, atlasId, used);
                }
            }
            if (activeAtlases >= maxAtlases) {
                return INVALID_LOCATION;
            }
            int atlasId = activeAtlases++;
            return assign(mapId, atlasId, 0);
        }

        private int assign(int mapId, int atlasId, int index) {
            int slotX = index % perRow;
            int slotY = index / perRow;
            int packed = packLocation(atlasId, slotX, slotY);
            atlasUsage[atlasId] = index + 1;
            mapToLocation.put(mapId, packed);
            return packed;
        }

        /** Releases all logical mappings and atlas counters for world-leave / reload cleanup. */
        public void clear() {
            mapToLocation.clear();
            Arrays.fill(atlasUsage, 0);
            activeAtlases = 0;
        }
    }
}
