package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies category-aware entity distance restrictions only after vanilla's
 * {@link EntityRenderDispatcher#shouldRender} has approved rendering.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherDistanceMixin {
    @Inject(method = "shouldRender", at = @At("RETURN"), cancellable = true)
    private void compilium$applyEntityDistancePolicy(
            Entity entity,
            Frustum frustum,
            double camX,
            double camY,
            double camZ,
            CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || EntityDistanceOptimizer.isDefaultNoOp()) {
            return;
        }
        EntityRenderer<? super Entity> renderer = ((EntityRenderDispatcher) (Object) this).getRenderer(entity);
        if (!EntityDistanceOptimizer.shouldRenderEntity(entity, renderer, camX, camY, camZ)) {
            cir.setReturnValue(false);
        }
    }
}
