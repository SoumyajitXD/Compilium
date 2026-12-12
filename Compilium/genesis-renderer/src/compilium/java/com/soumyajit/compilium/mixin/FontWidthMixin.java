package com.soumyajit.compilium.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.soumyajit.compilium.optimization.FontWidthCache;
import com.soumyajit.compilium.optimization.FontWidthCacheRegistry;
import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Bounded, resource-reload-invalidated cache for Font.width(String). */
@Mixin(Font.class)
public abstract class FontWidthMixin {
    @Unique
    private final FontWidthCache compilium$widthCache = FontWidthCacheRegistry.register(new FontWidthCache());

    @Inject(method = "width(Ljava/lang/String;)I", at = @At("HEAD"), cancellable = true)
    private void compilium$cachedWidth(String text, CallbackInfoReturnable<Integer> cir) {
        if (!RenderSystem.isOnRenderThread()) {
            return;
        }
        int cached = compilium$widthCache.get(text);
        if (cached >= 0) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "width(Ljava/lang/String;)I", at = @At("RETURN"))
    private void compilium$storeWidth(String text, CallbackInfoReturnable<Integer> cir) {
        if (!FontWidthCache.isEnabled() || !RenderSystem.isOnRenderThread() || compilium$widthCache.consumeHitFlag()) {
            return;
        }
        Integer result = cir.getReturnValue();
        if (result != null && result >= 0) {
            compilium$widthCache.put(text, result);
        }
    }
}
