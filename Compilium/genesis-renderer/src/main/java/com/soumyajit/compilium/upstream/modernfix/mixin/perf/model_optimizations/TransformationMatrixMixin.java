/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.2: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.model_optimizations;

import com.mojang.math.Transformation;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Objects;

@Mixin(Transformation.class)
public class TransformationMatrixMixin {
    @Shadow @Final private Matrix4f matrix;
    @Unique
    private Integer cachedHashCode = null;
    /**
     * @author embeddedt
     * @reason use cached hashcode if exists
     */
    @Overwrite(remap = false)
    public int hashCode() {
        int hash;
        if(cachedHashCode != null) {
            hash = cachedHashCode;
        } else {
            hash = Objects.hashCode(this.matrix);
            cachedHashCode = hash;
        }
        return hash;
    }
}
