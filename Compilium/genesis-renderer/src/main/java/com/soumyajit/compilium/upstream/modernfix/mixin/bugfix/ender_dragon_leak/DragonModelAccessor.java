/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.3: uses Mixin accessor instead of access transformer.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.bugfix.ender_dragon_leak;

import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EnderDragonRenderer.DragonModel.class)
public interface DragonModelAccessor {
    @Accessor("entity")
    void mfix$setEntity(EnderDragon entity);
}
