package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies configurable cloud height when the dimension supports clouds (non-NaN height).
 */
@Mixin(DimensionSpecialEffects.class)
public abstract class DimensionSpecialEffectsCloudMixin {
    @Inject(method = "getCloudHeight", at = @At("RETURN"), cancellable = true)
    private void compilium$overrideCloudHeight(CallbackInfoReturnable<Float> cir) {
        float base = cir.getReturnValueF();
        if (Float.isNaN(base)) {
            return;
        }
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        int configured = snap.cloudHeight();
        if (configured != 192) {
            cir.setReturnValue((float) configured);
        }
    }
}
