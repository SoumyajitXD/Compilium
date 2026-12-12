package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.ParticleRenderOptimizer;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;

/** Skips empty particle render-type buckets before shader/texture setup. */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineRenderMixin {
    @Redirect(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;", ordinal = 0),
            remap = false
    )
    private Object compilium$skipEmptyBucket(Map<?, ?> particlesMap, Object renderType) {
        Object bucket = particlesMap.get(renderType);
        if (bucket instanceof Iterable<?> iterable && ParticleRenderOptimizer.shouldSkipBucket(renderType, iterable)) {
            return null;
        }
        return bucket;
    }
}
