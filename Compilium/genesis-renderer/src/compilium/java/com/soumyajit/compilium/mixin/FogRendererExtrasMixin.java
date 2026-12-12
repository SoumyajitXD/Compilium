package com.soumyajit.compilium.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.extras.CompiliumFogController;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.embeddedt.embeddium.render.ShaderModBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Handles Compilium terrain fog toggles and True Darkness Nether/End fog brightness.
 * Yields to active shaders (Oculus / Zepholume) and preserves fluid/status-effect fogs.
 */
@Mixin(FogRenderer.class)
public abstract class FogRendererExtrasMixin {
    private static final float DISABLED_FOG_START = 1_000_000.0F;
    private static final float DISABLED_FOG_END = 2_000_000.0F;

    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void compilium$applyFogToggle(
            Camera camera,
            FogRenderer.FogMode fogMode,
            float farPlaneDistance,
            boolean shouldCreateFog,
            float partialTick,
            CallbackInfo ci
    ) {
        if (fogMode != FogRenderer.FogMode.FOG_TERRAIN) {
            return;
        }
        if (ShaderModBridge.areShadersEnabled()) {
            return;
        }
        if (camera.getFluidInCamera() != FogType.NONE) {
            return;
        }
        if (camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        String dimId = level.dimension().location().toString();
        if (!CompiliumFogController.isTerrainFogEnabled(dimId, false, snap)) {
            RenderSystem.setShaderFogStart(DISABLED_FOG_START);
            RenderSystem.setShaderFogEnd(DISABLED_FOG_END);
        }
    }

    @Inject(method = "setupColor", at = @At("TAIL"))
    private static void compilium$scaleDarknessFogColor(
            Camera camera,
            float partialTick,
            ClientLevel level,
            int renderDistanceChunks,
            float bossColorModifier,
            CallbackInfo ci
    ) {
        if (level == null || ShaderModBridge.areShadersEnabled() || camera.getFluidInCamera() != FogType.NONE) {
            return;
        }
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        float scale = CompiliumFogController.computeFogColorScale(level.dimension().location().toString(), false, snap);
        if (scale < 0.999F) {
            float[] fogColor = RenderSystem.getShaderFogColor();
            RenderSystem.setShaderFogColor(fogColor[0] * scale, fogColor[1] * scale, fogColor[2] * scale, fogColor[3]);
        }
    }
}
