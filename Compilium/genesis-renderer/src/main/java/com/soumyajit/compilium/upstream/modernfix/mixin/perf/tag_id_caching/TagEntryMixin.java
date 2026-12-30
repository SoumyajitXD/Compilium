/*
 * Derived from ModernFix by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium: package relocation and unified mixin gating.
 * See the accompanying ModernFix license and upstream modification record.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.tag_id_caching;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagEntry;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(TagEntry.class)
public class TagEntryMixin {
    @Shadow @Final private boolean tag;
    @Shadow @Final private ResourceLocation id;
    @Unique private volatile ExtraCodecs.TagOrElementLocation compilium$cachedLoc;

    /**
     * @author embeddedt
     * @reason use cached location, overwrite rather than inject to avoid allocs
     */
    @Overwrite
    private ExtraCodecs.TagOrElementLocation elementOrTag() {
        ExtraCodecs.TagOrElementLocation loc = compilium$cachedLoc;
        if(loc == null) {
            loc = new ExtraCodecs.TagOrElementLocation(this.id, this.tag);
            compilium$cachedLoc = loc;
        }
        return loc;
    }
}
