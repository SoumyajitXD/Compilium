package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Applies adaptive entity view-distance scaling while render chunks are updated, without mutating options. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererAdaptiveMixin {
    @ModifyArg(
            method = "updateRenderChunks",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;setViewScale(D)V"
            ),
            index = 0
    )
    private double compilium$scaleEntityViewDistance(double vanillaScale) {
        return vanillaScale * EntityDistanceOptimizer.effectiveScale();
    }
}
