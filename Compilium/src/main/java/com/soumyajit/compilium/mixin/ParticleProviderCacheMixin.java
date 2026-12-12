package com.soumyajit.compilium.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.soumyajit.compilium.optimization.ParticleProviderOptimizer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/** Caches ParticleType -> ParticleProvider lookups, bypassing registry key and map lookups per spawn. */
@Mixin(ParticleEngine.class)
public abstract class ParticleProviderCacheMixin {
    @Accessor("providers")
    protected abstract Map<ResourceLocation, ParticleProvider<?>> compilium$getProviders();

    @Accessor("level")
    protected abstract ClientLevel compilium$getLevel();

    @Unique
    private final ParticleProviderOptimizer<ParticleType<?>, ParticleProvider<?>> compilium$providerCache =
            new ParticleProviderOptimizer<>();

    @SuppressWarnings("unchecked")
    @Inject(method = "makeParticle", at = @At("HEAD"), cancellable = true)
    private <T extends ParticleOptions> void compilium$makeParticleFast(
            T options, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed,
            CallbackInfoReturnable<Particle> cir) {
        if (!ParticleProviderOptimizer.isEnabled() || options == null || !RenderSystem.isOnRenderThread()) {
            return;
        }
        ParticleType<?> type = options.getType();
        Object cached = compilium$providerCache.getFast(type);
        ParticleProvider<?> provider;
        if (cached == ParticleProviderOptimizer.MISSING) {
            cir.setReturnValue(null);
            return;
        } else if (cached != null) {
            provider = (ParticleProvider<?>) cached;
        } else {
            ResourceLocation key = BuiltInRegistries.PARTICLE_TYPE.getKey(type);
            provider = key == null ? null : this.compilium$getProviders().get(key);
            compilium$providerCache.putFast(type, provider);
        }
        if (provider == null) {
            cir.setReturnValue(null);
            return;
        }
        ParticleProvider<T> typedProvider = (ParticleProvider<T>) provider;
        cir.setReturnValue(typedProvider.createParticle(options, this.compilium$getLevel(), x, y, z, xSpeed, ySpeed, zSpeed));
    }

    @Inject(
            method = "register(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/client/particle/ParticleProvider;)V",
            at = @At("HEAD")
    )
    private void compilium$invalidateOnRegisterProvider(CallbackInfo ci) {
        compilium$providerCache.invalidate();
    }

    @Inject(
            method = "register(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/client/particle/ParticleProvider$Sprite;)V",
            at = @At("HEAD")
    )
    private void compilium$invalidateOnRegisterSprite(CallbackInfo ci) {
        compilium$providerCache.invalidate();
    }

    @Inject(
            method = "register(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/client/particle/ParticleEngine$SpriteParticleRegistration;)V",
            at = @At("HEAD")
    )
    private void compilium$invalidateOnRegisterSpriteReg(CallbackInfo ci) {
        compilium$providerCache.invalidate();
    }
}
