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
// Modified for Compilium 1.1.0-dev.2: Minecraft 1.20.1 Mojang mappings and policy integration.
package com.soumyajit.compilium.upstream.immediatelyfast.mixin;

import com.soumyajit.compilium.upstream.immediatelyfast.FontAtlasPolicy;
import net.minecraft.client.gui.font.FontTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Expands FontTexture glyph atlases from 256x256 to 2048x2048 to dramatically reduce
 * texture switching when rendering high-resolution or Unicode-heavy text.
 * Restart-gated via compilium-upstream.properties (immediatelyfast.font_atlas_resizing).
 */
@Mixin(value = FontTexture.class, priority = 500)
public abstract class FontAtlasResizeMixin {
    @ModifyConstant(method = "*", constant = @Constant(intValue = FontAtlasPolicy.VANILLA_SIZE))
    private int compilium$modifyGlyphAtlasSizeInt(int original) {
        return FontAtlasPolicy.resolveSize(true, original);
    }

    @ModifyConstant(method = "*", constant = @Constant(floatValue = (float) FontAtlasPolicy.VANILLA_SIZE))
    private float compilium$modifyGlyphAtlasSizeFloat(float original) {
        return FontAtlasPolicy.resolveSize(true, original);
    }
}
