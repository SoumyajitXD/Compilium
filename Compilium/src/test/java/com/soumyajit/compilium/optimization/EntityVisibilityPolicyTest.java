package com.soumyajit.compilium.optimization;

import com.mojang.blaze3d.vertex.PoseStack;
import com.soumyajit.compilium.optimization.EntityDistanceOptimizer.EntityCategory;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EntityVisibilityPolicyTest {
    private static class DefaultDummyRenderer extends EntityRenderer<Entity> {
        protected DefaultDummyRenderer(EntityRendererProvider.Context ctx) { super(ctx); }
        @Override public ResourceLocation getTextureLocation(Entity entity) { return null; }
    }

    private static class CustomShouldRenderRenderer extends EntityRenderer<Entity> {
        protected CustomShouldRenderRenderer(EntityRendererProvider.Context ctx) { super(ctx); }
        @Override public ResourceLocation getTextureLocation(Entity entity) { return null; }
        @Override public boolean shouldRender(Entity entity, Frustum frustum, double x, double y, double z) {
            return true;
        }
    }

    private static class InheritedCustomRenderer extends CustomShouldRenderRenderer {
        protected InheritedCustomRenderer(EntityRendererProvider.Context ctx) { super(ctx); }
    }

    private static class SrgNamedOverrideRenderer extends EntityRenderer<Entity> {
        protected SrgNamedOverrideRenderer(EntityRendererProvider.Context ctx) { super(ctx); }
        @Override public ResourceLocation getTextureLocation(Entity entity) { return null; }
        @SuppressWarnings("unused")
        public boolean m_5523_(Entity entity, Frustum frustum, double x, double y, double z) {
            return true;
        }
    }

    @BeforeEach
    void setup() {
        EntityDistanceOptimizer.resetAll();
        EntityDistanceOptimizer.setFeatureEnabled(true);
    }

    @AfterEach
    void teardown() {
        EntityDistanceOptimizer.resetAll();
    }

    @Test
    void originalRejectionIsNeverOverridden() {
        EntityDistanceOptimizer.setHostileScale(0.25D);
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.PASSIVE, 0.25D);
        EntityDistanceOptimizer.setExemptions(List.of("minecraft:zombie", "minecraft:*"));

        for (EntityCategory cat : EntityCategory.values()) {
            assertFalse(EntityDistanceOptimizer.evaluatePolicy(false, cat, false, false, 0.0D, 64.0D));
            assertFalse(EntityDistanceOptimizer.evaluatePolicy(false, cat, true, false, 0.0D, 64.0D));
            assertFalse(EntityDistanceOptimizer.evaluatePolicy(false, cat, false, true, 0.0D, 64.0D));
        }

        EntityDistanceOptimizer.setFeatureEnabled(false);
        assertFalse(EntityDistanceOptimizer.evaluatePolicy(false, EntityCategory.MISC, false, false, 0.0D, 64.0D));
    }

    @Test
    void categoryScalesAndHostileScaleRestrictIndependently() {
        EntityDistanceOptimizer.setHostileScale(0.5D);
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.PASSIVE, 0.75D);
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.ITEM, 0.25D);

        assertFalse(EntityDistanceOptimizer.isDefaultNoOp());
        assertEquals(0.5D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.HOSTILE), 1e-6);
        assertEquals(0.75D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.PASSIVE), 1e-6);
        assertEquals(0.25D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.ITEM), 1e-6);
        assertEquals(1.0D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.AMBIENT), 1e-6);
        assertEquals(1.0D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.PROJECTILE), 1e-6);
        assertEquals(1.0D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.MISC), 1e-6);
        assertEquals(1.0D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.SPECIAL), 1e-6);

        // Base view distance = 64 blocks. Hostile at 40 blocks (distSq=1600): 64 * 0.5 = 32 -> culled.
        assertFalse(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.HOSTILE, false, false, 40.0D * 40.0D, 64.0D));
        // Hostile at 30 blocks (distSq=900) -> rendered.
        assertTrue(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.HOSTILE, false, false, 30.0D * 30.0D, 64.0D));

        // Passive at 40 blocks: 64 * 0.75 = 48 -> rendered.
        assertTrue(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.PASSIVE, false, false, 40.0D * 40.0D, 64.0D));
        // Item at 20 blocks: 64 * 0.25 = 16 -> culled.
        assertFalse(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.ITEM, false, false, 20.0D * 20.0D, 64.0D));

        // HOSTILE composes hostileScale (0.5) and categoryScale(HOSTILE) (0.3) via Math.min.
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.HOSTILE, 0.3D);
        assertEquals(0.3D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.HOSTILE), 1e-6);
    }

    @Test
    void typeAndNamespaceExemptionsAreParsedAndEnforced() {
        EntityDistanceOptimizer.setExemptions(List.of("minecraft:creeper", "modded:*"));

        assertTrue(EntityDistanceOptimizer.hasExemptions());
        assertTrue(EntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "creeper")));
        assertTrue(EntityDistanceOptimizer.isExempt(new ResourceLocation("modded", "boss_minion")));
        assertFalse(EntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "zombie")));
        assertEquals(List.of("minecraft:creeper", "modded:*"), EntityDistanceOptimizer.getExemptionsList());

        EntityDistanceOptimizer.setHostileScale(0.25D);
        // Registry-exempt entity beyond reduced range is still permitted when original approved.
        assertTrue(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.HOSTILE, false, true, 50.0D * 50.0D, 64.0D));
        // Non-exempt entity at same distance is culled.
        assertFalse(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.HOSTILE, false, false, 50.0D * 50.0D, 64.0D));

        // Reloading replaces previous exemptions.
        EntityDistanceOptimizer.setExemptions(List.of("minecraft:skeleton"));
        assertFalse(EntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "creeper")));
        assertTrue(EntityDistanceOptimizer.isExempt(new ResourceLocation("minecraft", "skeleton")));
    }

    @Test
    void invalidConfigurationEntriesAreSafelyRejectedOrClamped() {
        assertFalse(EntityDistanceOptimizer.isValidExemptionSyntax(null));
        assertFalse(EntityDistanceOptimizer.isValidExemptionSyntax(""));
        assertFalse(EntityDistanceOptimizer.isValidExemptionSyntax("missingcolon"));
        assertFalse(EntityDistanceOptimizer.isValidExemptionSyntax("Bad:entry"));
        assertFalse(EntityDistanceOptimizer.isValidExemptionSyntax("x:bad path"));
        assertFalse(EntityDistanceOptimizer.isValidExemptionSyntax(":*"));
        assertFalse(EntityDistanceOptimizer.isValidExemptionSyntax("minecraft:"));
        assertTrue(EntityDistanceOptimizer.isValidExemptionSyntax("minecraft:zombie"));
        assertTrue(EntityDistanceOptimizer.isValidExemptionSyntax("minecraft:*"));

        EntityDistanceOptimizer.setExemptions(List.of("Bad:entry", "missingcolon", "x:bad path", ":*", "minecraft:cow"));
        assertEquals(List.of("minecraft:cow"), EntityDistanceOptimizer.getExemptionsList());

        // Scale clamping & NaN/Infinity handling.
        EntityDistanceOptimizer.setHostileScale(Double.NaN);
        assertEquals(1.0D, EntityDistanceOptimizer.hostileScale(), 1e-6);
        EntityDistanceOptimizer.setHostileScale(Double.POSITIVE_INFINITY);
        assertEquals(1.0D, EntityDistanceOptimizer.hostileScale(), 1e-6);
        EntityDistanceOptimizer.setHostileScale(0.05D);
        assertEquals(0.25D, EntityDistanceOptimizer.hostileScale(), 1e-6);
        EntityDistanceOptimizer.setHostileScale(4.0D);
        assertEquals(1.0D, EntityDistanceOptimizer.hostileScale(), 1e-6);

        EntityDistanceOptimizer.setCategoryScale(EntityCategory.AMBIENT, Double.NaN);
        assertEquals(1.0D, EntityDistanceOptimizer.categoryScale(EntityCategory.AMBIENT), 1e-6);
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.AMBIENT, 0.1D);
        assertEquals(0.25D, EntityDistanceOptimizer.categoryScale(EntityCategory.AMBIENT), 1e-6);
        // SPECIAL category cannot be scaled below 1.0.
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.SPECIAL, 0.25D);
        assertEquals(1.0D, EntityDistanceOptimizer.categoryScale(EntityCategory.SPECIAL), 1e-6);
    }

    @Test
    void conservativeExemptionsAndCustomRendererDetectionWork() {
        EntityDistanceOptimizer.setHostileScale(0.25D);
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.MISC, 0.25D);

        // Conservative exemption (boss/multipart/vehicle/passenger/glowing/large bounds) keeps entity visible.
        assertTrue(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.HOSTILE, true, false, 55.0D * 55.0D, 64.0D));
        // SPECIAL category is always exempt.
        assertTrue(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.SPECIAL, false, false, 55.0D * 55.0D, 64.0D));

        // Custom EntityRenderer shouldRender detection.
        assertTrue(EntityDistanceOptimizer.usesDefaultShouldRender(DefaultDummyRenderer.class));
        assertFalse(EntityDistanceOptimizer.usesDefaultShouldRender(CustomShouldRenderRenderer.class));
        assertFalse(EntityDistanceOptimizer.usesDefaultShouldRender(InheritedCustomRenderer.class));
        assertFalse(EntityDistanceOptimizer.usesDefaultShouldRender(SrgNamedOverrideRenderer.class));
        assertFalse(EntityDistanceOptimizer.usesDefaultShouldRender(null));
        assertFalse(EntityDistanceOptimizer.usesDefaultShouldRender(Object.class));

        // Null entity/renderer are conservatively exempt.
        assertTrue(EntityDistanceOptimizer.isConservativelyExempt(null, null));
    }

    @Test
    void disabledFeaturePreservesOriginalDecision() {
        EntityDistanceOptimizer.setHostileScale(0.25D);
        EntityDistanceOptimizer.setCategoryScale(EntityCategory.ITEM, 0.25D);
        EntityDistanceOptimizer.setFeatureEnabled(false);

        assertTrue(EntityDistanceOptimizer.isDefaultNoOp());
        assertEquals(1.0D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.HOSTILE), 1e-6);
        assertEquals(1.0D, EntityDistanceOptimizer.effectiveCategoryScale(EntityCategory.ITEM), 1e-6);
        assertTrue(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.HOSTILE, false, false, 55.0D * 55.0D, 64.0D));
        assertTrue(EntityDistanceOptimizer.evaluatePolicy(true, EntityCategory.ITEM, false, false, 55.0D * 55.0D, 64.0D));
        assertFalse(EntityDistanceOptimizer.evaluatePolicy(false, EntityCategory.HOSTILE, false, false, 0.0D, 64.0D));
    }
}
