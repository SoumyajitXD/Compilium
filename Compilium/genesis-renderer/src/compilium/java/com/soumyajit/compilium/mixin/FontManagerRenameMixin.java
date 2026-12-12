package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.FontWidthCacheRegistry;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Invalidates cached Font.width(String) entries whenever font renames change (e.g. Force Unicode Font toggle). */
@Mixin(FontManager.class)
public abstract class FontManagerRenameMixin {
    @Inject(method = "setRenames", at = @At("HEAD"))
    private void compilium$invalidateFontWidthsOnRename(Map<ResourceLocation, ResourceLocation> renames, CallbackInfo ci) {
        FontWidthCacheRegistry.invalidateAll();
    }
}
