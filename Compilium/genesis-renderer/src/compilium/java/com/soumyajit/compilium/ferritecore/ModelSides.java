/*
 * Derived from FerriteCore (MIT), Copyright (c) 2020 malte0811.
 * See LICENSE-FerriteCore.txt. Adapted to preserve incomplete custom side
 * maps and avoid changing the model builder's input map.
 */
package com.soumyajit.compilium.ferritecore;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Optional compact immutable quad lists for SimpleBakedModel. */
public final class ModelSides {
    private static final Direction[] SIDES = Direction.values();
    private static final Map<Direction, List<BakedQuad>> EMPTY;

    static {
        Map<Direction, List<BakedQuad>> empty = new EnumMap<>(Direction.class);
        for (Direction side : SIDES) {
            empty.put(side, List.of());
        }
        EMPTY = Map.copyOf(empty);
    }

    private ModelSides() {
    }

    public static List<BakedQuad> minimizeUnculled(List<BakedQuad> quads) {
        if (quads.stream().anyMatch(java.util.Objects::isNull)) {
            return quads;
        }
        return List.copyOf(quads);
    }

    public static Map<Direction, List<BakedQuad>> minimizeCulled(Map<Direction, List<BakedQuad>> quadsBySide) {
        if (quadsBySide.size() != SIDES.length) {
            return quadsBySide;
        }
        Map<Direction, List<BakedQuad>> compact = new EnumMap<>(Direction.class);
        boolean allEmpty = true;
        for (Direction side : SIDES) {
            List<BakedQuad> quads = quadsBySide.get(side);
            if (quads == null || quads.stream().anyMatch(java.util.Objects::isNull)) {
                return quadsBySide;
            }
            compact.put(side, List.copyOf(quads));
            allEmpty &= quads.isEmpty();
        }
        return allEmpty ? EMPTY : compact;
    }
}
