package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.client.CosmeticParticleSettings;
import com.soumyajit.compilium.optimization.CosmeticParticleBudget;
import net.minecraft.client.Minecraft;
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
        ParticleType<?> type = options.getType();
        CosmeticParticleSettings.recordTotalSpawn();
        if (!CosmeticParticleSettings.weatherParticlesEnabled
                && (type == ParticleTypes.RAIN || type == ParticleTypes.DRIPPING_WATER
                    || type == ParticleTypes.SPLASH || type == ParticleTypes.SNOWFLAKE)) {
            cir.setReturnValue(null);
            return;
        }
        if (!CosmeticParticleSettings.smokeParticlesEnabled
                && (type == ParticleTypes.SMOKE || type == ParticleTypes.LARGE_SMOKE
                    || type == ParticleTypes.CAMPFIRE_COSY_SMOKE || type == ParticleTypes.CAMPFIRE_SIGNAL_SMOKE)) {
            cir.setReturnValue(null);
            return;
        }
        if (!CosmeticParticleSettings.explosionParticlesEnabled
                && (type == ParticleTypes.EXPLOSION || type == ParticleTypes.EXPLOSION_EMITTER || type == ParticleTypes.POOF)) {
            cir.setReturnValue(null);
            return;
        }
        if (!CosmeticParticleSettings.potionParticlesEnabled
                && (type == ParticleTypes.EFFECT || type == ParticleTypes.INSTANT_EFFECT
                    || type == ParticleTypes.ENTITY_EFFECT || type == ParticleTypes.AMBIENT_ENTITY_EFFECT
                    || type == ParticleTypes.WITCH)) {
            cir.setReturnValue(null);
            return;
        }
        if (!CosmeticParticleSettings.fireworkParticlesEnabled
                && (type == ParticleTypes.FIREWORK || type == ParticleTypes.FLASH)) {
            cir.setReturnValue(null);
            return;
        }
        if (!CosmeticParticleSettings.portalParticlesEnabled
                && (type == ParticleTypes.PORTAL || type == ParticleTypes.REVERSE_PORTAL)) {
            cir.setReturnValue(null);
            return;
        }
        int distCap = CosmeticParticleSettings.particleDistanceCap;
        if (distCap > 0) {
            var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = x - cam.x;
            double dy = y - cam.y;
            double dz = z - cam.z;
            if (dx * dx + dy * dy + dz * dz > (double) distCap * distCap) {
                cir.setReturnValue(null);
                return;
            }
        }
        boolean ambient = type == ParticleTypes.ASH || type == ParticleTypes.WHITE_ASH
                || type == ParticleTypes.CRIMSON_SPORE || type == ParticleTypes.WARPED_SPORE
                || type == ParticleTypes.SPORE_BLOSSOM_AIR || type == ParticleTypes.CHERRY_LEAVES;
        if (!ambient) {
            CosmeticParticleSettings.recordTotalAdmitted();
            return;
        }
        if (!CosmeticParticleSettings.ambientParticlesEnabled) {
            cir.setReturnValue(null);
            return;
        }
        if (!CosmeticParticleSettings.observing()) {
            CosmeticParticleSettings.recordTotalAdmitted();
            return;
        }
        boolean suppressed = compilium$budget.shouldSuppress(CosmeticParticleSettings.limiting(), true, CosmeticParticleSettings.effectiveBudget());
        CosmeticParticleSettings.record(suppressed);
        if (suppressed) {
            cir.setReturnValue(null);
        } else {
            CosmeticParticleSettings.recordTotalAdmitted();
        }
    }
}

