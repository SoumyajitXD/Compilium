package com.soumyajit.compilium.optimization;

import com.mojang.blaze3d.vertex.PoseStack;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockEntityExemptionsTest {
    private interface CustomShouldRenderInterface extends BlockEntityRenderer<BlockEntity> {
        @Override
        default boolean shouldRender(BlockEntity blockEntity, Vec3 cameraPos) {
            return true;
        }
    }

    private static class DefaultBlockEntityRenderer implements BlockEntityRenderer<BlockEntity> {
        @Override
        public void render(BlockEntity be, float partialTick, PoseStack poseStack, MultiBufferSource buf, int light, int overlay) { }
    }

    private static class DirectOverrideBlockEntityRenderer extends DefaultBlockEntityRenderer {
        @Override
        public boolean shouldRender(BlockEntity blockEntity, Vec3 cameraPos) {
            return true;
        }
    }

    private static class InheritedOverrideBlockEntityRenderer extends DirectOverrideBlockEntityRenderer { }

    private static class InterfaceOverrideBlockEntityRenderer implements CustomShouldRenderInterface {
        @Override
        public void render(BlockEntity be, float partialTick, PoseStack poseStack, MultiBufferSource buf, int light, int overlay) { }
    }

    @AfterEach
    void clear() {
        BlockEntityDistanceOptimizer.setExemptions(List.of());
        BlockEntityDistanceOptimizer.setEnabled(false);
        BlockEntityDistanceOptimizer.resetDistanceScale();
        BlockEntityDistanceOptimizer.setManualDistanceCap(0);
    }

    @Test
    void exactAndNamespaceExemptionsAreParsedOnceAndReplaceOnReload() {
        BlockEntityDistanceOptimizer.setExemptions(List.of("minecraft:chest", "example:*", "Bad:entry", "missingcolon", "x:bad path", ":*"));
        assertTrue(BlockEntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "chest")));
        assertTrue(BlockEntityDistanceOptimizer.isExempt(new ResourceLocation("example", "machine")));
        assertFalse(BlockEntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "furnace")));
        assertEquals(List.of("example:*", "minecraft:chest"), BlockEntityDistanceOptimizer.getExemptionsList());

        assertTrue(BlockEntityDistanceOptimizer.isValidExemptionSyntax("minecraft:chest"));
        assertTrue(BlockEntityDistanceOptimizer.isValidExemptionSyntax("example:*"));
        assertFalse(BlockEntityDistanceOptimizer.isValidExemptionSyntax("Bad:entry"));
        assertFalse(BlockEntityDistanceOptimizer.isValidExemptionSyntax("missingcolon"));

        // Resource / config reload replaces prior exemptions cleanly.
        BlockEntityDistanceOptimizer.setExemptions(List.of("minecraft:furnace"));
        assertFalse(BlockEntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "chest")));
        assertFalse(BlockEntityDistanceOptimizer.isExempt(new ResourceLocation("example", "machine")));
        assertTrue(BlockEntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "furnace")));
        BlockEntityDistanceOptimizer.setExemptions(null);
        assertFalse(BlockEntityDistanceOptimizer.hasExemptions());
        assertTrue(BlockEntityDistanceOptimizer.getExemptionsList().isEmpty());
    }

    @Test
    void worldTransitionAndConfigReloadResetDistanceStateCleanly() {
        BlockEntityDistanceOptimizer.setEnabled(true);
        BlockEntityDistanceOptimizer.setDistanceScale(0.5D);
        BlockEntityDistanceOptimizer.setManualDistanceCap(32);
        BlockEntityDistanceOptimizer.setExemptions(List.of("minecraft:beacon"));

        // Simulate config unload / world transition reset.
        BlockEntityDistanceOptimizer.setEnabled(false);
        BlockEntityDistanceOptimizer.resetDistanceScale();
        BlockEntityDistanceOptimizer.setManualDistanceCap(0);
        BlockEntityDistanceOptimizer.setExemptions(List.of());

        assertFalse(BlockEntityDistanceOptimizer.isEnabled());
        assertEquals(1.0D, BlockEntityDistanceOptimizer.distanceScale(), 1e-6);
        assertEquals(0, BlockEntityDistanceOptimizer.manualDistanceCap());
        assertFalse(BlockEntityDistanceOptimizer.hasExemptions());
        assertTrue(BlockEntityDistanceOptimizer.isWithinDistance(0, 0, 0, 50.0D, 0.0D, 0.0D, 64));
    }

    @Test
    void rendererHierarchyAndInterfaceOverridesAreDetected() {
        assertTrue(BlockEntityDistanceOptimizer.usesDefaultShouldRender(DefaultBlockEntityRenderer.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(DirectOverrideBlockEntityRenderer.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(InheritedOverrideBlockEntityRenderer.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(InterfaceOverrideBlockEntityRenderer.class));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(null));
        assertFalse(BlockEntityDistanceOptimizer.usesDefaultShouldRender(Object.class));
    }

    @Test
    void shaderRestrictionsDisableManualBlockEntityDistanceCap() {
        assertTrue(ModCompatibility.canAdjustBlockEntityDistance(ModCompatibility.OculusState.ABSENT));
        assertTrue(ModCompatibility.canAdjustBlockEntityDistance(ModCompatibility.OculusState.SHADERS_DISABLED));
        assertFalse(ModCompatibility.canAdjustBlockEntityDistance(ModCompatibility.OculusState.SHADERS_ENABLED));
        assertFalse(ModCompatibility.canAdjustBlockEntityDistance(ModCompatibility.OculusState.UNKNOWN));

        BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(
                48, ModCompatibility.canAdjustBlockEntityDistance(ModCompatibility.OculusState.SHADERS_DISABLED));
        assertEquals(48, BlockEntityDistanceOptimizer.manualDistanceCap());

        BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(
                48, ModCompatibility.canAdjustBlockEntityDistance(ModCompatibility.OculusState.SHADERS_ENABLED));
        assertEquals(0, BlockEntityDistanceOptimizer.manualDistanceCap());

        BlockEntityDistanceOptimizer.setManualDistanceCapIfAllowed(
                48, ModCompatibility.canAdjustBlockEntityDistance(ModCompatibility.OculusState.UNKNOWN));
        assertEquals(0, BlockEntityDistanceOptimizer.manualDistanceCap());
    }
}
