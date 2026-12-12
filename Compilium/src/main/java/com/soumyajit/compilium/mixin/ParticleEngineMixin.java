package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.client.CosmeticParticleSettings;
import com.soumyajit.compilium.optimization.CosmeticParticleBudget;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Optional reduction of a narrow set of ambient biome decorations, before allocation. */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {
    @Unique private final CosmeticParticleBudget compilium$budget = new CosmeticParticleBudget();

    @Inject(method = "tick", at = @At("HEAD"))
    private void compilium$resetBudget(CallbackInfo ci) { compilium$budget.reset(); }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void compilium$resetOnWorldChange(net.minecraft.client.multiplayer.ClientLevel level, CallbackInfo ci) {
        compilium$budget.reset();
    }

    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void compilium$limitAmbient(ParticleOptions options, double x, double y, double z,
                                        double vx, double vy, double vz, CallbackInfoReturnable<Particle> cir) {
        if (!CosmeticParticleSettings.observing()) return;
        ParticleType<?> type = options.getType();
        boolean ambient = type == ParticleTypes.ASH || type == ParticleTypes.WHITE_ASH
                || type == ParticleTypes.CRIMSON_SPORE || type == ParticleTypes.WARPED_SPORE
                || type == ParticleTypes.SPORE_BLOSSOM_AIR || type == ParticleTypes.CHERRY_LEAVES;
        if (!ambient) return;
        boolean suppressed = compilium$budget.shouldSuppress(CosmeticParticleSettings.limiting(), true, CosmeticParticleSettings.effectiveBudget());
        CosmeticParticleSettings.record(suppressed);
        if (suppressed) cir.setReturnValue(null);
    }
}

