/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.3: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.attribute_supplier_dedup;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Replaces AttributeSupplier's ImmutableMap with a more compact open-addressed map. */
@Mixin(AttributeSupplier.class)
public class AttributeSupplierMixin {
    @Shadow
    @Final
    @Mutable
    private Map<Attribute, AttributeInstance> instances;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void useCompactJavaMap(Map<Attribute, AttributeInstance> instances, CallbackInfo ci) {
        this.instances = new Object2ObjectOpenHashMap<>(this.instances);
    }
}
