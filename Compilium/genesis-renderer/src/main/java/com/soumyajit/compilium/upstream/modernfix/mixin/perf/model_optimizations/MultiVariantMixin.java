/*
 * Derived from ModernFix by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium: package relocation and unified mixin gating.
 * See the accompanying ModernFix license and upstream modification record.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.model_optimizations;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.client.renderer.block.model.MultiVariant;
import net.minecraft.client.renderer.block.model.Variant;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;
import java.util.function.Function;

@Mixin(value = MultiVariant.class, priority = 700)
public abstract class MultiVariantMixin {
    @Shadow public abstract List<Variant> getVariants();

    /**
     * @author embeddedt
     * @reason avoid streams, try to optimize for common case
     */
    @Overwrite
    public void resolveParents(Function<ResourceLocation, UnbakedModel> modelGetter) {
        var variants = this.getVariants();
        // There is usually only a single variant
        if (variants.size() == 1) {
            modelGetter.apply(variants.get(0).getModelLocation()).resolveParents(modelGetter);
        } else if(variants.size() > 1) {
            ObjectOpenHashSet<ResourceLocation> seenLocations = new ObjectOpenHashSet<>(variants.size());
            for (var variant : variants) {
                var location = variant.getModelLocation();
                if (seenLocations.add(location)) {
                    modelGetter.apply(location).resolveParents(modelGetter);
                }
            }
        }
    }
}
