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
// Modified for Compilium 1.1.0-dev.2: Minecraft 1.20.1 Mojang mappings and Embeddium SodiumBufferBuilder safety check.
package com.soumyajit.compilium.upstream.immediatelyfast.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import me.jellysquid.mods.sodium.client.render.vertex.buffer.ExtendedBufferBuilder;
import me.jellysquid.mods.sodium.client.render.vertex.buffer.SodiumBufferBuilder;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Caches the last RenderType/VertexConsumer and ResourceLocation/FontSet within a single
 * Font.StringRenderOutput draw pass to eliminate redundant map lookups per glyph.
 */
@Mixin(targets = "net.minecraft.client.gui.Font$StringRenderOutput", priority = 500)
public abstract class FastTextDrawerMixin {
    @Unique
    private RenderType compilium$lastRenderType;

    @Unique
    private VertexConsumer compilium$lastVertexConsumer;

    @Unique
    private ResourceLocation compilium$lastFont;

    @Unique
    private FontSet compilium$lastFontSet;

    @Redirect(method = "accept",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/MultiBufferSource;getBuffer(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer compilium$reduceGetBufferCalls(MultiBufferSource instance, RenderType renderType) {
        // Non-consolidatable render types (e.g. connected primitives) require BufferSource to flush per draw.
        if (renderType == null || !renderType.canConsolidateConsecutiveGeometry()) {
            this.compilium$lastRenderType = null;
            this.compilium$lastVertexConsumer = null;
            return instance.getBuffer(renderType);
        }
        final boolean isBufferInvalid = compilium$isConsumerInvalid(this.compilium$lastVertexConsumer);
        if (!isBufferInvalid && this.compilium$lastRenderType == renderType && this.compilium$lastVertexConsumer != null) {
            return this.compilium$lastVertexConsumer;
        }
        this.compilium$lastRenderType = renderType;
        return this.compilium$lastVertexConsumer = instance.getBuffer(renderType);
    }

    @Redirect(method = "accept",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/Font;getFontSet(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/gui/font/FontSet;"))
    private FontSet compilium$reduceGetFontSetCalls(Font instance, ResourceLocation id) {
        if (id != null && this.compilium$lastFont == id && this.compilium$lastFontSet != null) {
            return this.compilium$lastFontSet;
        }
        this.compilium$lastFont = id;
        return this.compilium$lastFontSet = ((FontSetAccessor) instance).compilium$getFontSet(id);
    }

    @Unique
    private static boolean compilium$isConsumerInvalid(VertexConsumer consumer) {
        if (consumer == null) {
            return true;
        }
        if (consumer instanceof BufferBuilder bufferBuilder) {
            return !bufferBuilder.building();
        }
        if (consumer instanceof SodiumBufferBuilder sodiumBuilder) {
            // Embeddium's fast delegate wraps ExtendedBufferBuilder. Validate both the
            // underlying building state and that switchFormat has not replaced the delegate.
            BufferBuilder original = sodiumBuilder.getOriginalBufferBuilder();
            return original == null
                    || !original.building()
                    || (original instanceof ExtendedBufferBuilder extended && extended.sodium$getDelegate() != sodiumBuilder);
        }
        // Never assume an unknown VertexConsumer wrapper (e.g. Oculus/Iris or mod delegates)
        // remains valid across arbitrary draw calls.
        return true;
    }
}
