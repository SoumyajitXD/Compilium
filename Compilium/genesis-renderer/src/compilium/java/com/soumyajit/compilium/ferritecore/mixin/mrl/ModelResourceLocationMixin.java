/*
 * Derived from FerriteCore (MIT), Copyright (c) 2020 malte0811.
 * See LICENSE-FerriteCore.txt. Adapted to the Forge 1.20.1 constructors.
 */
package com.soumyajit.compilium.ferritecore.mixin.mrl;

import com.soumyajit.compilium.ferritecore.VariantDeduplicator;
import net.minecraft.client.resources.model.ModelResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelResourceLocation.class)
public class ModelResourceLocationMixin {
    @Shadow
    @Final
    @Mutable
    private String variant;

    // 1.20.1 already preserves the ResourceLocation path and namespace when
    // delegating to its private constructor; both public overloads normalize
    // the variant before this hook.
    @Inject(method = {
            "<init>(Lnet/minecraft/resources/ResourceLocation;Ljava/lang/String;)V",
            "<init>(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"
    }, at = @At("TAIL"), require = 2)
    private void compilium$deduplicateVariant(CallbackInfo ci) {
        variant = VariantDeduplicator.canonicalize(variant);
    }
}
