/*
 * Derived from FerriteCore 6.0.1 (MIT), Copyright (c) 2020 malte0811.
 * Upstream commit: e123616aefd912a8ab8a59493d1f9248db79f8dc.
 * Modified for Compilium 1.1.0-dev.2: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.ferritecore.mixin.dedupmultipart;

import malte0811.ferritecore.impl.Deduplicator;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.MultiPartBakedModel;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Predicate;

@Mixin(MultiPartBakedModel.Builder.class)
public class MixinMultipartBuilder {
    @Redirect(
            method = "build",
            at = @At(value = "NEW", target = "(Ljava/util/List;)Lnet/minecraft/client/resources/model/MultiPartBakedModel;")
    )
    public MultiPartBakedModel build(List<Pair<Predicate<BlockState>, BakedModel>> selectors) {
        return Deduplicator.makeMultipartModel(selectors);
    }
}
