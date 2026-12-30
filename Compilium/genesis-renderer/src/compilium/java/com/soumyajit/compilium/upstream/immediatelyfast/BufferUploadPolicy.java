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

import java.util.Locale;

public final class BufferUploadPolicy {
    private BufferUploadPolicy() {
    }

    public static boolean supportsGpu(String vendor) {
        return vendor != null && !vendor.isBlank() && !vendor.toLowerCase(Locale.ROOT).startsWith("apple");
    }

    public static boolean canReuse(boolean supportedGpu, boolean dynamic, int allocatedSize, int remaining) {
        return supportedGpu && dynamic && remaining > 0 && allocatedSize >= remaining;
    }
}
