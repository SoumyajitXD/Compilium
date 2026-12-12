package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.EntityNameTagOptimizer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Eliminates per-entity {@code Component.getString()} {@code StringBuilder} allocation in
 * {@link EntityRenderer#renderNameTag} when checking for the {@code "deadmau5"} name tag.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityNameTagMixin {
    @Redirect(
            method = "renderNameTag",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/chat/Component;getString()Ljava/lang/String;"
            )
    )
    private String compilium$fastDeadmau5Check(Component component) {
        if (!EntityNameTagOptimizer.isEnabled()) {
            return component.getString();
        }
        return EntityNameTagOptimizer.isDeadmau5(component) ? "deadmau5" : "";
    }
}
