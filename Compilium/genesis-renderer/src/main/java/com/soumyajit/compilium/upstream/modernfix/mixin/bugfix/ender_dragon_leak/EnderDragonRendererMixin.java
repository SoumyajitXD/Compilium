/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.3: package relocation, accessor usage, and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.bugfix.ender_dragon_leak;

import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clears the cached EnderDragon entity reference after rendering to prevent leaking the ClientLevel. */
@Mixin(EnderDragonRenderer.class)
public abstract class EnderDragonRendererMixin {
    @Shadow @Final private EnderDragonRenderer.DragonModel model;

    @Inject(
            method = "render(Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN")
    )
    private void clearDragonEntityReference(CallbackInfo ci) {
        ((DragonModelAccessor) this.model).mfix$setEntity(null);
    }
}
