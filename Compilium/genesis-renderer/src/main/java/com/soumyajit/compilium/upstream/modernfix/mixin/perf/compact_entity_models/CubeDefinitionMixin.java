/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.2: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.compact_entity_models;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;

@Mixin(CubeDefinition.class)
public class CubeDefinitionMixin {
    @Unique
    private static final Cache<List<Object>, ModelPart.Cube> MFIX_CUBE_CACHE = CacheBuilder.newBuilder()
            .weakValues()
            .maximumSize(16384)
            .build();

    /**
     * @author embeddedt
     * @reason deduplicate creation of Cube objects
     */
    @WrapOperation(method = "bake", at = @At(value = "NEW", target = "(IIFFFFFFFFFZFFLjava/util/Set;)Lnet/minecraft/client/model/geom/ModelPart$Cube;"))
    private ModelPart.Cube modernfix$deduplicateCube(int texCoordU, int texCoordV, float originX, float originY, float originZ,
                                                     float dimensionX, float dimensionY, float dimensionZ, float gtowX,
                                                     float growY, float growZ, boolean mirror, float texScaleU,
                                                     float texScaleV, Set visibleFaces,
                                                     Operation<ModelPart.Cube> original) {
        if (visibleFaces == null) {
            return original.call(texCoordU, texCoordV, originX, originY, originZ, dimensionX, dimensionY, dimensionZ, gtowX, growY, growZ, mirror, texScaleU, texScaleV, null);
        }
        List<Object> cacheKey = List.of(texCoordU, texCoordV, originX, originY, originZ, dimensionX, dimensionY, dimensionZ, gtowX, growY, growZ, mirror, texScaleU, texScaleV, Set.copyOf(visibleFaces));
        ModelPart.Cube cached = MFIX_CUBE_CACHE.getIfPresent(cacheKey);
        if (cached != null) {
            return cached;
        }
        try {
            return MFIX_CUBE_CACHE.get(cacheKey, () -> original.call(
                    texCoordU, texCoordV, originX, originY, originZ,
                    dimensionX, dimensionY, dimensionZ,
                    gtowX, growY, growZ, mirror, texScaleU, texScaleV, visibleFaces
            ));
        } catch (ExecutionException e) {
            throw new RuntimeException(e.getCause() != null ? e.getCause() : e);
        }
    }
}
