package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.config.CompiliumConfigService;
import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Global font shadow toggle matching Sodium/Embeddium Extras behavior.
 */
@Mixin(Font.class)
public abstract class FontShadowMixin {
    @ModifyVariable(
            method = "renderText(Ljava/lang/String;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)F",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private boolean compilium$overrideStringShadow(boolean dropShadow) {
        return dropShadow && CompiliumConfigService.effectiveOrDefaults().fontShadowsEnabled();
    }

    @ModifyVariable(
            method = "renderText(Lnet/minecraft/util/FormattedCharSequence;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)F",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private boolean compilium$overrideSequenceShadow(boolean dropShadow) {
        return dropShadow && CompiliumConfigService.effectiveOrDefaults().fontShadowsEnabled();
    }
}
