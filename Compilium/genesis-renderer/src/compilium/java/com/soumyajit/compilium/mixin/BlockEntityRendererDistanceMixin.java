package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.BlockEntityDistanceOptimizer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Applies opt-in distance restrictions only after the renderer's own visibility decision.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRendererDistanceMixin {
    @SuppressWarnings({"rawtypes", "unchecked"})
    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;shouldRender(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/phys/Vec3;)Z"
            )
    )
    private boolean compilium$fastShouldRender(BlockEntityRenderer renderer, BlockEntity blockEntity, Vec3 cameraPos) {
        if (!renderer.shouldRender(blockEntity, cameraPos)) return false;
        boolean hvActive = BlockEntityDistanceOptimizer.isMaxDistanceCullingEnabled();
        boolean noAllocActive = BlockEntityDistanceOptimizer.isEnabled();
        if (!hvActive && !noAllocActive) return true;

        double scale = BlockEntityDistanceOptimizer.distanceScale();
        boolean adaptiveActive = noAllocActive && scale < 0.999D;
        boolean capActive = noAllocActive && BlockEntityDistanceOptimizer.manualDistanceCap() > 0;
        if ((hvActive || adaptiveActive || capActive)
                && BlockEntityDistanceOptimizer.usesDefaultShouldRender(renderer.getClass())
                && !renderer.shouldRenderOffScreen(blockEntity)
                && (!BlockEntityDistanceOptimizer.hasExemptions()
                    || !BlockEntityDistanceOptimizer.isExempt(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType())))) {
            BlockPos pos = blockEntity.getBlockPos();
            boolean inHv = !hvActive || BlockEntityDistanceOptimizer.isWithinHorizontalVertical(
                    pos.getX(), pos.getY(), pos.getZ(), cameraPos.x, cameraPos.y, cameraPos.z);
            boolean inCap = !(adaptiveActive || capActive) || BlockEntityDistanceOptimizer.isWithinDistance(
                    pos.getX(), pos.getY(), pos.getZ(),
                    cameraPos.x, cameraPos.y, cameraPos.z,
                    renderer.getViewDistance());
            if (inHv && inCap) {
                return true;
            }
            // Only allocate/query render bounding box when outside distance cap to preserve large multiblocks.
            AABB bounds = blockEntity.getRenderBoundingBox();
            return bounds == null || !Double.isFinite(bounds.getXsize()) || !Double.isFinite(bounds.getYsize())
                    || !Double.isFinite(bounds.getZsize()) || bounds.getXsize() > 4.0D
                    || bounds.getYsize() > 4.0D || bounds.getZsize() > 4.0D;
        }
        return true;
    }
}
