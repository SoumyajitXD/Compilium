/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.3: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.bugfix.concurrency;

import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.IdentityHashMap;
import java.util.Map;

/** Fixes missing double-checked locking in MappedRegistry#getOrCreateTag under concurrent access. */
@Mixin(value = MappedRegistry.class, priority = 500)
public abstract class MappedRegistryMixin<T> {
    @Shadow private volatile Map<TagKey<T>, HolderSet.Named<T>> tags;

    @Shadow protected abstract HolderSet.Named<T> createTag(TagKey<T> key);

    /**
     * @author embeddedt (issue found by Uncandango)
     * @reason vanilla does not use the correct double-checked locking paradigm, which leads to race conditions
     */
    @Overwrite
    public HolderSet.Named<T> getOrCreateTag(TagKey<T> key) {
        HolderSet.Named<T> named = this.tags.get(key);
        if (named == null) {
            synchronized (this) {
                named = this.tags.get(key);
                if (named == null) {
                    named = this.createTag(key);
                    Map<TagKey<T>, HolderSet.Named<T>> map = new IdentityHashMap<>(this.tags);
                    map.put(key, named);
                    this.tags = map;
                }
            }
        }
        return named;
    }
}
