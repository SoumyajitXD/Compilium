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
// Modified for Compilium 1.1.0-dev.2: pure testable policy for glyph atlas resizing.
package com.soumyajit.compilium.upstream.immediatelyfast;

/** Pure policy helper for ImmediatelyFast-derived glyph atlas sizing. */
public final class FontAtlasPolicy {
    public static final int VANILLA_SIZE = 256;
    public static final int RESIZED_SIZE = 2048;

    private FontAtlasPolicy() {}

    public static int resolveSize(boolean enabled, int original) {
        return enabled && original == VANILLA_SIZE ? RESIZED_SIZE : original;
    }

    public static float resolveSize(boolean enabled, float original) {
        return enabled && original == (float) VANILLA_SIZE ? (float) RESIZED_SIZE : original;
    }

    public static boolean isValidTextureSize(int size) {
        return size == VANILLA_SIZE || size == RESIZED_SIZE;
    }
}
