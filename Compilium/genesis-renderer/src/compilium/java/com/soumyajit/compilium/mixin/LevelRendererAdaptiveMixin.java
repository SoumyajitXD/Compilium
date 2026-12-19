package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.client.CompiliumClient;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies adaptive entity view-distance scaling while render chunks are updated, without mutating options. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererAdaptiveMixin {
    @Inject(method = "allChanged()V", at = @At("HEAD"))
    private void compilium$onRendererReload(CallbackInfo ci) {
        CompiliumClient.onRendererReload();
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void compilium$onWorldRendererLevelChanging(CallbackInfo ci) {
        CompiliumClient.onWorldRendererLevelChanging();
    }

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
