/*
 * Derived from FerriteCore 6.0.1 (MIT), Copyright (c) 2020 malte0811.
 * Upstream commit: e123616aefd912a8ab8a59493d1f9248db79f8dc.
 * Modified for Compilium 1.1.0-dev.2: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.ferritecore.mixin.dedupbakedquad;

import net.minecraft.client.renderer.block.model.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BakedQuad.class)
public interface BakedQuadAccess {
    @Accessor
    @Mutable
    void setVertices(int[] newVertexData);
}
