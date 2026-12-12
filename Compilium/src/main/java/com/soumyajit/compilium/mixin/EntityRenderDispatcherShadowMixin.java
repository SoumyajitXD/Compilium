package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.EntityShadowOptimizer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Overrides {@link EntityRenderDispatcher#setRenderShadow(boolean)} when adaptive shadow suppression is active. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherShadowMixin {
    @ModifyVariable(method = "setRenderShadow", at = @At("HEAD"), argsOnly = true)
    private boolean compilium$overrideRenderShadow(boolean renderShadow) {
        return !EntityShadowOptimizer.isTemporarilyDisabled() && renderShadow;
    }
}
