/*
 * Derived from ModernFix by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium: package relocation and unified mixin gating.
 * See the accompanying ModernFix license and upstream modification record.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.forge_registry_lambda;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = RegistryObject.class, remap = false)
public class RegistryObjectMixin<T> {
    @Shadow private @Nullable T value;

    @Shadow @Final private ResourceLocation name;

    /**
     * @author embeddedt
     * @reason avoid lambda allocation on every call
     */
    @Overwrite
    public T get() {
        T ret = this.value;
        if(ret == null) {
            throw new NullPointerException("Registry Object not present: " + this.name);
        }
        return ret;
    }
}
