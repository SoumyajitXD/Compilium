package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.TextureAnimationThrottler;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adaptive throttling hook for TextureAtlas.cycleAnimationFrames(). */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasAnimationMixin {
    @Unique
    private int compilium$atlasTickCounter;

    @Inject(method = "cycleAnimationFrames", at = @At("HEAD"), cancellable = true)
    private void compilium$throttleAnimationFrames(CallbackInfo ci) {
        if (!TextureAnimationThrottler.shouldRunTick(this.compilium$atlasTickCounter++)) {
            ci.cancel();
        }
    }
}
