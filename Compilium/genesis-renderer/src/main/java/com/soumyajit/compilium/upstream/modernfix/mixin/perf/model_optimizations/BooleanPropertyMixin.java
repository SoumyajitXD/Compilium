/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.2: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.model_optimizations;

import com.google.common.collect.ImmutableSet;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BooleanProperty.class)
public class BooleanPropertyMixin {
    /**
     * There is no point comparing the immutable sets in any two instances of this class, as they will always be
     * the same.
     */
    @Redirect(method = "equals", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/ImmutableSet;equals(Ljava/lang/Object;)Z", remap = false), remap = false)
    private boolean skipEqualityCheck(ImmutableSet instance, Object object) {
        return true;
    }
}
