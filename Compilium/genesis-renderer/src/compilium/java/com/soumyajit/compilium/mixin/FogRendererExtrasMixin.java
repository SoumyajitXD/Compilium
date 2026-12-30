package com.soumyajit.compilium.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.extras.CompiliumFogController;
import com.soumyajit.compilium.extras.TrueDarknessEngine;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.embeddedt.embeddium.render.ShaderModBridge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger COMPILIUM_DIAG_LOG = LoggerFactory.getLogger("Compilium");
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
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        boolean shadersActive = ShaderModBridge.areShadersEnabled();
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        String dimId = level.dimension().location().toString();
        boolean applyTerrainFogOverrides = !shadersActive
                && camera.getFluidInCamera() == FogType.NONE
                && !(camera.getEntity() instanceof LivingEntity living
                        && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS)));
        if (applyTerrainFogOverrides && !CompiliumFogController.isTerrainFogEnabled(dimId, false, snap)) {
            RenderSystem.setShaderFogStart(DISABLED_FOG_START);
            RenderSystem.setShaderFogEnd(DISABLED_FOG_END);
        }

        // One-shot per-dimension diagnostic log (emitted strictly once per dimension/shader entry).
        SodiumWorldRenderer swr = SodiumWorldRenderer.instanceNullable();
        int renderedSections = swr != null ? swr.getVisibleChunkCount() : 0;
        int totalSections = swr != null ? swr.getTotalSectionCount() : 0;
        if (CompiliumFogController.shouldEmitDimensionDiag(dimId, shadersActive, renderedSections)) {
            float[] rgba = RenderSystem.getShaderFogColor();
            float r = (rgba != null && rgba.length > 0) ? rgba[0] : -1.0F;
            float g = (rgba != null && rgba.length > 1) ? rgba[1] : -1.0F;
            float b = (rgba != null && rgba.length > 2) ? rgba[2] : -1.0F;
            float a = (rgba != null && rgba.length > 3) ? rgba[3] : -1.0F;
            TrueDarknessEngine.Mode mode = TrueDarknessEngine.Mode.parse(snap.darknessMode());
            boolean darknessActive = TrueDarknessEngine.isDarknessActive(
                    mode, dimId, level.dimensionType().hasSkyLight(), shadersActive, snap);
            boolean fogOcclusion = SodiumClientMod.options().performance.useFogOcclusion;
            String fogShape = String.valueOf(RenderSystem.getShaderFogShape());
            COMPILIUM_DIAG_LOG.info(CompiliumFogController.formatDimensionDiag(
                    dimId,
                    shadersActive,
                    shouldCreateFog,
                    RenderSystem.getShaderFogStart(),
                    RenderSystem.getShaderFogEnd(),
                    fogShape,
                    r, g, b, a,
                    snap.endFogEnabled(),
                    mode.name(),
                    darknessActive,
                    fogOcclusion,
                    renderedSections,
                    totalSections
            ));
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
        if (camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) {
            return;
        }
        CompiliumConfigSnapshot snap = CompiliumConfigService.effectiveOrDefaults();
        float scale = CompiliumFogController.computeFogColorScale(level.dimension().location().toString(), false, snap);
        if (scale < 0.999F) {
            float[] fogColor = RenderSystem.getShaderFogColor();
            if (fogColor != null && fogColor.length >= 4) {
                RenderSystem.setShaderFogColor(fogColor[0] * scale, fogColor[1] * scale, fogColor[2] * scale, fogColor[3]);
            }
        }
    }
}
