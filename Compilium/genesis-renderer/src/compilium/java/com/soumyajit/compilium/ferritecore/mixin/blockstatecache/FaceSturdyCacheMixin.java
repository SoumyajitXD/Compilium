/*
 * Derived from FerriteCore (MIT), Copyright (c) 2020 malte0811.
 * See LICENSE-FerriteCore.txt. Adapted to target the completed cache constructor.
 */
package com.soumyajit.compilium.ferritecore.mixin.blockstatecache;

import com.soumyajit.compilium.ferritecore.FaceSturdyDeduplicator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase$Cache")
public class FaceSturdyCacheMixin {
    @Shadow
    @Final
    @Mutable
    private boolean[] faceSturdy;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void compilium$deduplicateFaceSturdy(CallbackInfo ci) {
        faceSturdy = FaceSturdyDeduplicator.canonicalize(faceSturdy);
    }
}
