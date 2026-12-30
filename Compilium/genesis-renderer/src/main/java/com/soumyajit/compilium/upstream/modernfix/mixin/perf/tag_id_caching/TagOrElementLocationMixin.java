/*
 * Derived from ModernFix by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium: package relocation and unified mixin gating.
 * See the accompanying ModernFix license and upstream modification record.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.tag_id_caching;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ExtraCodecs.TagOrElementLocation.class)
public class TagOrElementLocationMixin {
    @Shadow @Final private boolean tag;
    @Shadow @Final private ResourceLocation id;
    @Unique private volatile String compilium$cachedDecoratedId;

    /**
     * @author embeddedt
     * @reason use cached ID, overwrite rather than inject to avoid allocs
     */
    @Overwrite
    private String decoratedId() {
        String id = compilium$cachedDecoratedId;
        if(id == null) {
            id = this.tag ? "#" + this.id : this.id.toString();
            compilium$cachedDecoratedId = id;
        }
        return id;
    }
}
