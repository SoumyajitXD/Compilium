package com.soumyajit.compilium.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.extras.TrueDarknessEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.embeddedt.embeddium.render.ShaderModBridge;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies Compilium True Darkness to the 16x16 lightmap immediately prior to upload.
 * Automatically yields when shaders (Oculus / Zepholume) are active.
 */
@Mixin(LightTexture.class)
public abstract class LightTextureMixin {
    @Shadow
    @Final
    private NativeImage lightPixels;

    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(
            method = "updateLightTexture",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/texture/DynamicTexture;upload()V",
                    ordinal = 0
            )
    )
    private void compilium$applyTrueDarkness(float partialTick, CallbackInfo ci) {
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        TrueDarknessEngine.Mode mode = TrueDarknessEngine.Mode.parse(snap.darknessMode());
        if (mode == TrueDarknessEngine.Mode.OFF) {
            return;
        }
        ClientLevel level = this.minecraft.level;
        if (level == null) {
            return;
        }
        String dimId = level.dimension().location().toString();
        boolean hasSkyLight = level.dimensionType().hasSkyLight();
        boolean shadersActive = ShaderModBridge.areShadersEnabled();
        if (!TrueDarknessEngine.isDarknessActive(mode, dimId, hasSkyLight, shadersActive, snap)) {
            return;
        }

        boolean isOverworld = "minecraft:overworld".equals(dimId);
        float moonFactor = TrueDarknessEngine.computeMoonFactor(
                level.getMoonBrightness(),
                snap.darknessUseMoonPhases(),
                snap.darknessNewMoonBrightness(),
                snap.darknessFullMoonBrightness()
        );
        float effectiveFloor = TrueDarknessEngine.computeEffectiveFloor(mode, moonFactor, hasSkyLight, isOverworld);

        float skyDarken = level.getSkyDarken(partialTick);
        float nightVision = 0.0f;
        LivingEntity player = this.minecraft.player;
        if (player != null && player.hasEffect(MobEffects.NIGHT_VISION)) {
            nightVision = 1.0f;
        }
        float skyFlash = level.getSkyFlashTime() > 0 ? 1.0f : 0.0f;
        boolean blockLightOnly = snap.darknessBlockLightOnly();

        for (int sky = 0; sky < 16; sky++) {
            for (int block = 0; block < 16; block++) {
                int abgr = this.lightPixels.getPixelRGBA(block, sky);
                int darkened = TrueDarknessEngine.transformLightmapPixel(
                        abgr, block, sky, effectiveFloor, skyDarken, blockLightOnly, nightVision, skyFlash
                );
                if (darkened != abgr) {
                    this.lightPixels.setPixelRGBA(block, sky, darkened);
                }
            }
        }
    }
}
