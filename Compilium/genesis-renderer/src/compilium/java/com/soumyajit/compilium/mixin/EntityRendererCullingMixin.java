package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.EntityCullingOptimizer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.extensions.IForgeBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Eliminates per-entity per-frame AABB.inflate(0.5) allocation during vanilla Frustum culling. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererCullingMixin<T extends Entity> {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void compilium$shouldRenderNoAlloc(T entity, Frustum frustum, double camX, double camY, double camZ,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (!EntityCullingOptimizer.isEnabled() || frustum == null || frustum.getClass() != Frustum.class) {
            return;
        }
        if (!entity.shouldRender(camX, camY, camZ)) {
            cir.setReturnValue(false);
            return;
        }
        if (entity.noCulling) {
            cir.setReturnValue(true);
            return;
        }
        AABB box = entity.getBoundingBoxForCulling();
        if (box.equals(IForgeBlockEntity.INFINITE_EXTENT_AABB)) {
            cir.setReturnValue(true);
            return;
        }
        double minX = box.minX - 0.5D;
        double minY = box.minY - 0.5D;
        double minZ = box.minZ - 0.5D;
        double maxX = box.maxX + 0.5D;
        double maxY = box.maxY + 0.5D;
        double maxZ = box.maxZ + 0.5D;
        if (EntityCullingOptimizer.needsFallbackBox(minX, minY, minZ, maxX, maxY, maxZ)) {
            return;
        }
        // A rejection is final, but a visible entity must continue through the
        // original method so Embeddium's additional visibility hook can run.
        if (!((FrustumAccessor) frustum).compilium$cubeInFrustum(minX, minY, minZ, maxX, maxY, maxZ)) {
            cir.setReturnValue(false);
        }
    }
}
