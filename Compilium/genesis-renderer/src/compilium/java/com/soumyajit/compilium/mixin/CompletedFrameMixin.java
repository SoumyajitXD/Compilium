package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.client.CompiliumClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Measures presentation-call cadence, not GPU execution or display scanout. */
@Mixin(Minecraft.class)
public abstract class CompletedFrameMixin {
    @Shadow public boolean noRender;

    @Inject(method = "runTick(Z)V", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay()V", shift = At.Shift.AFTER))
    private void compilium$afterDisplayUpdate(boolean tick, CallbackInfo ci) {
        CompiliumClient.onFramePresented(!this.noRender);
    }
}
