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
package com.soumyajit.compilium.upstream.immediatelyfast.mixin;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.systems.RenderSystem;
import com.soumyajit.compilium.upstream.immediatelyfast.FontLookupSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.function.Function;

/** The upstream overridden-font storage cache, restricted to render-thread lookups. */
@Mixin(value = FontManager.class, priority = 500)
public abstract class FastFontLookupMixin {
    @Shadow @Final private Map<ResourceLocation, FontSet> fontSets;
    @Shadow private Map<ResourceLocation, ResourceLocation> renames;

    @Unique
    private volatile FontLookupSnapshot<ResourceLocation, FontSet> compilium$fontLookup;

    @Inject(method = {"apply", "setRenames", "close"}, at = @At("HEAD"))
    private void compilium$invalidateFontLookup(CallbackInfo ci) {
        compilium$fontLookup = null;
    }

    @Inject(method = {"apply", "setRenames"}, at = @At("RETURN"))
    private void compilium$rebuildFontLookup(CallbackInfo ci) {
        // Vanilla passes immutable rename maps. Modded mutable maps must retain their
        // original dynamic lookup behavior, as FontManager stores them by reference.
        if (RenderSystem.isOnRenderThread() && this.renames instanceof ImmutableMap<?, ?>) {
            compilium$fontLookup = new FontLookupSnapshot<>(
                    this.fontSets, this.renames, Minecraft.DEFAULT_FONT, Minecraft.UNIFORM_FONT);
        }
    }

    @ModifyArg(method = {"createFont", "createFontFilterFishy"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font;<init>(Ljava/util/function/Function;Z)V"),
            index = 0)
    private Function<ResourceLocation, FontSet> compilium$cachedFontLookup(Function<ResourceLocation, FontSet> original) {
        return id -> {
            var snapshot = compilium$fontLookup;
            if (!RenderSystem.isOnRenderThread() || snapshot == null) {
                return original.apply(id);
            }
            FontSet fontSet = snapshot.lookup(id);
            return fontSet != null ? fontSet : original.apply(id);
        };
    }
}

