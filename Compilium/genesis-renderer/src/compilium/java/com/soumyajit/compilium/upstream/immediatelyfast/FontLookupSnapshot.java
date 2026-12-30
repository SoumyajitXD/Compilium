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
// Modified for Compilium 1.1.0-dev.1: Minecraft 1.20.1 Mojang mappings, lifecycle and compatibility adaptation.
package com.soumyajit.compilium.upstream.immediatelyfast;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable resolved font lookup for one successfully applied font generation. */
public final class FontLookupSnapshot<K, V> {
    private final Map<K, V> resolved;
    private final K defaultId;
    private final K uniformId;
    private final V defaultFont;
    private final V uniformFont;

    public FontLookupSnapshot(Map<K, V> fonts, Map<K, K> renames, K defaultId, K uniformId) {
        this.defaultId = Objects.requireNonNull(defaultId);
        this.uniformId = Objects.requireNonNull(uniformId);
        Map<K, V> result = new HashMap<>(fonts.size());
        fonts.forEach((key, value) -> {
            if (key != null && value != null) {
                result.put(key, value);
            }
        });
        // FontManager applies a single rename; absent destinations must fall
        // through to the original missing-font lookup.
        renames.forEach((from, to) -> {
            if (from == null) {
                return;
            }
            V font = to == null ? null : fonts.get(to);
            if (font == null) {
                result.remove(from);
            } else {
                result.put(from, font);
            }
        });
        this.resolved = Map.copyOf(result);
        this.defaultFont = this.resolved.get(defaultId);
        this.uniformFont = this.resolved.get(uniformId);
    }

    public V lookup(K id) {
        if (id == null) {
            return null;
        }
        if (defaultId == id || defaultId.equals(id)) {
            return defaultFont;
        }
        if (uniformId == id || uniformId.equals(id)) {
            return uniformFont;
        }
        return resolved.get(id);
    }
}
