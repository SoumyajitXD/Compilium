/*
 * Derived from ImmediatelyFast (LGPL-3.0-or-later) for Compilium 1.1.0-dev.2.
 * Exposes package-private Font#getFontSet without altering access transformers.
 */
package com.soumyajit.compilium.upstream.immediatelyfast.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Font.class)
public interface FontSetAccessor {
    @Invoker("getFontSet")
    FontSet compilium$getFontSet(ResourceLocation id);
}
