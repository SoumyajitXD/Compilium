package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.optimization.FontWidthCacheRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LanguageSelectScreen;
import net.minecraft.client.resources.language.LanguageManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.CompletableFuture;

/**
 * Fast language reload: reloads only LanguageManager instead of all resource packs
 * when {@code extras.fastLanguageReload} is enabled.
 */
@Mixin(LanguageSelectScreen.class)
public abstract class LanguageSelectScreenMixin {
    @Shadow
    @Final
    LanguageManager languageManager;

    @Redirect(
            method = "onDone",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Minecraft;reloadResourcePacks()Ljava/util/concurrent/CompletableFuture;"
            )
    )
    private CompletableFuture<Void> compilium$fastLanguageReload(Minecraft minecraft) {
        if (!CompiliumConfigService.effectiveOrDefaults().fastLanguageReload()) {
            return minecraft.reloadResourcePacks();
        }
        this.languageManager.onResourceManagerReload(minecraft.getResourceManager());
        FontWidthCacheRegistry.invalidateAll();
        return CompletableFuture.completedFuture(null);
    }
}
