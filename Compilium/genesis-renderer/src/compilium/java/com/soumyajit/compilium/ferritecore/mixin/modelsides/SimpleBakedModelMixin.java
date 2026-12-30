/*
 * Derived from FerriteCore (MIT), Copyright (c) 2020 malte0811.
 * See LICENSE-FerriteCore.txt. Adapted to the terminal Forge constructor.
 */
package com.soumyajit.compilium.ferritecore.mixin.modelsides;

import com.soumyajit.compilium.ferritecore.ModelSides;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

@Mixin(SimpleBakedModel.class)
public class SimpleBakedModelMixin {
    @Shadow
    @Final
    @Mutable
    protected Map<Direction, List<BakedQuad>> culledFaces;

    @Shadow
    @Final
    @Mutable
    protected List<BakedQuad> unculledFaces;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void compilium$minimizeFaceLists(CallbackInfo ci) {
        unculledFaces = ModelSides.minimizeUnculled(unculledFaces);
        culledFaces = ModelSides.minimizeCulled(culledFaces);
    }
}
