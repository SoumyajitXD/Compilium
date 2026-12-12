package com.soumyajit.compilium.optimization;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.entity.PartEntity;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Adaptive and category-aware entity view-distance policy.
 *
 * <p>Global scale is applied via {@code LevelRenderer.updateRenderChunks} without mutating
 * {@code options.txt}. Category-specific and hostile distance scaling, registry/namespace
 * exemptions, and conservative special-entity exemptions are evaluated after vanilla's own
 * {@code EntityRenderDispatcher.shouldRender} decision and may only further restrict eligible
 * entities—never force rendering when the original renderer rejected.
 */
public final class EntityDistanceOptimizer {
    public enum EntityCategory {
        HOSTILE,
        PASSIVE,
        AMBIENT,
        PROJECTILE,
        ITEM,
        MISC,
        SPECIAL
    }

    private record Exemptions(Set<ResourceLocation> types, Set<String> namespaces) { }

    private static volatile boolean featureEnabled = true;
    private static volatile double distanceScale = 1.0D;
    private static volatile double manualScale = 1.0D;
    private static volatile double hostileScale = 1.0D;
    private static volatile boolean useMaxEntityDistance;
    private static volatile int maxHorizontalBlocks = 64;
    private static volatile double maxHorizontalSq = 64.0D * 64.0D;
    private static volatile int maxVerticalBlocks = 32;

    // Indexed by EntityCategory.ordinal() for allocation-free, lock-free reads on the render thread.
    // Published via copy-on-write volatile reference so config updates are immediately visible.
    private static volatile double[] categoryScales = createDefaultCategoryScales();
    private static volatile Exemptions exemptions = new Exemptions(Set.of(), Set.of());

    private static final ClassValue<Boolean> DEFAULT_SHOULD_RENDER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!EntityRenderer.class.isAssignableFrom(type)) {
                return Boolean.FALSE;
            }
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                if (hasCustomShouldRender(c)) {
                    return Boolean.FALSE;
                }
            }
            return Boolean.TRUE;
        }
    };

    private EntityDistanceOptimizer() { }

    private static double[] createDefaultCategoryScales() {
        double[] scales = new double[EntityCategory.values().length];
        for (int i = 0; i < scales.length; i++) {
            scales[i] = 1.0D;
        }
        return scales;
    }

    private static double clampScale(double scale) {
        return Double.isFinite(scale) ? Math.max(0.25D, Math.min(1.0D, scale)) : 1.0D;
    }

    // --- Global & Adaptive Scale (existing API preserved) ---

    /** Sets the adaptive entity view-distance scale, clamped to [0.25, 1.0]. */
    public static void setDistanceScale(double scale) {
        distanceScale = clampScale(scale);
    }

    public static double distanceScale() {
        return distanceScale;
    }

    /** Manual and adaptive reductions compose without either changing the other's setting. */
    public static double effectiveScale() {
        return Math.min(manualScale, distanceScale);
    }

    public static void setManualScale(double scale) {
        manualScale = clampScale(scale);
    }

    public static double manualScale() {
        return manualScale;
    }

    public static void resetDistanceScale() {
        distanceScale = 1.0D;
    }

    // --- Feature Gate & Category Scales ---

    public static void setFeatureEnabled(boolean enabled) {
        featureEnabled = enabled;
    }

    public static boolean isFeatureEnabled() {
        return featureEnabled;
    }

    public static void setHostileScale(double scale) {
        hostileScale = clampScale(scale);
    }

    public static double hostileScale() {
        return hostileScale;
    }

    public static synchronized void setCategoryScale(EntityCategory category, double scale) {
        if (category == null || category == EntityCategory.SPECIAL) {
            return;
        }
        double[] next = categoryScales.clone();
        next[category.ordinal()] = clampScale(scale);
        categoryScales = next;
    }

    public static double categoryScale(EntityCategory category) {
        if (category == null) {
            return 1.0D;
        }
        return categoryScales[category.ordinal()];
    }

    public static synchronized void setCategoryScales(EnumMap<EntityCategory, Double> scales) {
        double[] next = createDefaultCategoryScales();
        if (scales != null) {
            for (var entry : scales.entrySet()) {
                EntityCategory category = entry.getKey();
                if (category != null && category != EntityCategory.SPECIAL) {
                    next[category.ordinal()] = clampScale(entry.getValue() != null ? entry.getValue() : 1.0D);
                }
            }
        }
        categoryScales = next;
    }

    public static synchronized void resetCategoryScales() {
        categoryScales = createDefaultCategoryScales();
    }

    /** Effective category multiplier; HOSTILE composes hostileScale with HOSTILE category scale. */
    public static double effectiveCategoryScale(EntityCategory category) {
        if (!featureEnabled || category == null || category == EntityCategory.SPECIAL) {
            return 1.0D;
        }
        double catScale = categoryScales[category.ordinal()];
        if (category == EntityCategory.HOSTILE) {
            return Math.min(hostileScale, catScale);
        }
        return catScale;
    }

    public static void setMaxDistanceCulling(boolean enabled, int horizontalBlocks, int verticalBlocks) {
        int h = Math.max(16, Math.min(256, horizontalBlocks));
        int v = Math.max(16, Math.min(256, verticalBlocks));
        maxHorizontalBlocks = h;
        maxHorizontalSq = (double) h * (double) h;
        maxVerticalBlocks = v;
        useMaxEntityDistance = enabled;
    }

    public static boolean isMaxDistanceCullingEnabled() { return useMaxEntityDistance; }
    public static int maxHorizontalBlocks() { return maxHorizontalBlocks; }
    public static int maxVerticalBlocks() { return maxVerticalBlocks; }

    /**
     * Zero-allocation horizontal (XZ squared) and vertical (|Y|) bounding-box distance check.
     * Clamps camera position to the entity's AABB so large entities whose origin is outside
     * range are not culled while any part of their bounding box is within range.
     */
    public static boolean isWithinHorizontalVerticalBounds(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            double camX, double camY, double camZ,
            double horizSqLimit, double vertLimit
    ) {
        double cx = camX < minX ? minX : (camX > maxX ? maxX : camX);
        double cy = camY < minY ? minY : (camY > maxY ? maxY : camY);
        double cz = camZ < minZ ? minZ : (camZ > maxZ ? maxZ : camZ);
        double dy = Math.abs(cy - camY);
        if (dy > vertLimit) {
            return false;
        }
        double dx = cx - camX;
        double dz = cz - camZ;
        return (dx * dx + dz * dz) <= horizSqLimit;
    }

    /** Returns true when category/hostile/horizontal-vertical distance filtering is a guaranteed no-op. */
    public static boolean isDefaultNoOp() {
        if (useMaxEntityDistance) {
            return false;
        }
        if (!featureEnabled) {
            return true;
        }
        if (hostileScale < 0.999D) {
            return false;
        }
        double[] scales = categoryScales;
        for (int i = 0; i < scales.length; i++) {
            if (i != EntityCategory.SPECIAL.ordinal() && scales[i] < 0.999D) {
                return false;
            }
        }
        return true;
    }

    // --- Registry & Namespace Exemptions ---

    /** Validates {@code namespace:path} or {@code namespace:*} exemption syntax. */
    public static boolean isValidExemptionSyntax(String entry) {
        if (entry == null || entry.length() > 256) {
            return false;
        }
        if (entry.endsWith(":*")) {
            String namespace = entry.substring(0, entry.length() - 2);
            ResourceLocation probe = ResourceLocation.tryParse(namespace + ":probe");
            return probe != null && !namespace.isEmpty() && probe.getNamespace().equals(namespace);
        }
        if (entry.indexOf(':') > 0) {
            ResourceLocation id = ResourceLocation.tryParse(entry);
            return id != null && !id.getPath().isEmpty();
        }
        return false;
    }

    /** Parse once on config reload; identifiers are never parsed in the render loop. */
    public static void setExemptions(List<? extends String> entries) {
        Set<ResourceLocation> types = new HashSet<>();
        Set<String> namespaces = new HashSet<>();
        int count = 0;
        if (entries != null) {
            for (String entry : entries) {
                if (++count > 1024) {
                    break;
                }
                if (entry == null || entry.length() > 256) {
                    continue;
                }
                if (entry.endsWith(":*")) {
                    String namespace = entry.substring(0, entry.length() - 2);
                    ResourceLocation probe = ResourceLocation.tryParse(namespace + ":probe");
                    if (probe != null && !namespace.isEmpty() && probe.getNamespace().equals(namespace)) {
                        namespaces.add(namespace);
                    }
                } else if (entry.indexOf(':') > 0) {
                    ResourceLocation id = ResourceLocation.tryParse(entry);
                    if (id != null && !id.getPath().isEmpty()) {
                        types.add(id);
                    }
                }
            }
        }
        exemptions = new Exemptions(Set.copyOf(types), Set.copyOf(namespaces));
    }

    public static boolean isExempt(ResourceLocation id) {
        Exemptions current = exemptions;
        return id != null && (current.types().contains(id) || current.namespaces().contains(id.getNamespace()));
    }

    public static boolean hasExemptions() {
        Exemptions current = exemptions;
        return !current.types().isEmpty() || !current.namespaces().isEmpty();
    }

    public static List<String> getExemptionsList() {
        Exemptions current = exemptions;
        List<String> list = new ArrayList<>(current.namespaces().size() + current.types().size());
        for (String ns : current.namespaces()) {
            list.add(ns + ":*");
        }
        for (ResourceLocation id : current.types()) {
            list.add(id.toString());
        }
        Collections.sort(list);
        return List.copyOf(list);
    }

    // --- Custom EntityRenderer Detection ---

    public static boolean usesDefaultShouldRender(Class<?> rendererClass) {
        return rendererClass != null && DEFAULT_SHOULD_RENDER.get(rendererClass);
    }

    private static boolean hasCustomShouldRender(Class<?> type) {
        // Vanilla base entity/mob renderers are safe; MobRenderer only adds leash-holder frustum checks
        // and leashed mobs are conservatively exempted at runtime.
        if (type == EntityRenderer.class
                || type == LivingEntityRenderer.class
                || type == MobRenderer.class
                || type == HumanoidMobRenderer.class) {
            return false;
        }
        if (declaresShouldRender(type)) {
            return true;
        }
        for (Class<?> parent : type.getInterfaces()) {
            if (hasCustomShouldRender(parent)) {
                return true;
            }
        }
        return false;
    }

    private static boolean declaresShouldRender(Class<?> clazz) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.isBridge() || m.isSynthetic()) {
                continue;
            }
            String name = m.getName();
            if (!"m_5523_".equals(name) && !"shouldRender".equals(name)) {
                continue;
            }
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 5
                    && Entity.class.isAssignableFrom(p[0])
                    && p[1] == Frustum.class
                    && p[2] == double.class
                    && p[3] == double.class
                    && p[4] == double.class) {
                return true;
            }
        }
        return false;
    }

    // --- Categorization & Visibility Policy ---

    public static EntityCategory categorize(Entity entity) {
        if (entity == null) {
            return EntityCategory.MISC;
        }
        if (entity instanceof Player
                || !entity.canChangeDimensions()
                || entity instanceof EnderDragon
                || entity instanceof WitherBoss) {
            return EntityCategory.SPECIAL;
        }
        if (entity instanceof Enemy || entity.getType().getCategory() == MobCategory.MONSTER) {
            return EntityCategory.HOSTILE;
        }
        if (entity instanceof AmbientCreature || entity.getType().getCategory() == MobCategory.AMBIENT) {
            return EntityCategory.AMBIENT;
        }
        if (entity instanceof Animal
                || entity instanceof WaterAnimal
                || entity instanceof AbstractVillager
                || entity instanceof AbstractGolem) {
            return EntityCategory.PASSIVE;
        }
        MobCategory mobCategory = entity.getType().getCategory();
        if (mobCategory == MobCategory.CREATURE
                || mobCategory == MobCategory.WATER_CREATURE
                || mobCategory == MobCategory.UNDERGROUND_WATER_CREATURE
                || mobCategory == MobCategory.AXOLOTLS
                || mobCategory == MobCategory.WATER_AMBIENT) {
            return EntityCategory.PASSIVE;
        }
        if (entity instanceof Projectile) {
            return EntityCategory.PROJECTILE;
        }
        if (entity instanceof ItemEntity || entity instanceof ExperienceOrb) {
            return EntityCategory.ITEM;
        }
        return EntityCategory.MISC;
    }

    /**
     * Conservative exemption check for bosses, multipart entities, vehicles/passengers,
     * glowing entities, leashed mobs, large/non-finite bounds, and custom renderers.
     */
    public static boolean isConservativelyExempt(Entity entity, EntityRenderer<?> renderer) {
        if (entity == null || renderer == null) {
            return true;
        }
        if (!entity.canChangeDimensions()
                || entity instanceof EnderDragon
                || entity instanceof WitherBoss
                || entity instanceof Player) {
            return true;
        }
        if (entity.isMultipartEntity() || entity instanceof PartEntity<?>) {
            return true;
        }
        if (entity.isVehicle() || entity.isPassenger()) {
            return true;
        }
        if (entity.isCurrentlyGlowing()) {
            return true;
        }
        if (entity instanceof Mob mob && mob.isLeashed()) {
            return true;
        }
        if (!usesDefaultShouldRender(renderer.getClass())) {
            return true;
        }
        AABB bounds = entity.getBoundingBox();
        return bounds == null
                || !Double.isFinite(bounds.getXsize())
                || !Double.isFinite(bounds.getYsize())
                || !Double.isFinite(bounds.getZsize())
                || bounds.getXsize() > 4.0D
                || bounds.getYsize() > 4.0D
                || bounds.getZsize() > 4.0D;
    }

    /**
     * Pure, allocation-free distance check against {@code baseViewDistance * effectiveCategoryScale(category)}.
     */
    public static boolean isWithinCategoryDistance(double distSq, double baseViewDistance, EntityCategory category) {
        double scale = effectiveCategoryScale(category);
        if (scale >= 0.999D) {
            return true;
        }
        if (baseViewDistance <= 0.0D || !Double.isFinite(baseViewDistance)) {
            return false;
        }
        double eff = baseViewDistance * scale;
        return distSq < (eff * eff);
    }

    /**
     * Unit-testable visibility policy evaluation. Never forces rendering when {@code originalShouldRender} is false.
     */
    public static boolean evaluatePolicy(
            boolean originalShouldRender,
            EntityCategory category,
            boolean conservativeExempt,
            boolean registryExempt,
            double distSq,
            double baseViewDistance) {
        if (!originalShouldRender) {
            return false;
        }
        if (!featureEnabled || conservativeExempt || registryExempt || category == EntityCategory.SPECIAL) {
            return true;
        }
        return isWithinCategoryDistance(distSq, baseViewDistance, category);
    }

    /**
     * Allocation-free entity distance evaluation called after vanilla {@code EntityRenderDispatcher.shouldRender}
     * has returned {@code true}.
     */
    public static boolean shouldRenderEntity(Entity entity, EntityRenderer<?> renderer, double camX, double camY, double camZ) {
        boolean maxDist = useMaxEntityDistance;
        if (!maxDist && (!featureEnabled || isDefaultNoOp())) {
            return true;
        }
        if (isConservativelyExempt(entity, renderer)) {
            return true;
        }
        if (hasExemptions()) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if (isExempt(id)) {
                return true;
            }
        }
        AABB bounds = entity.getBoundingBox();
        if (maxDist && bounds != null
                && !isWithinHorizontalVerticalBounds(
                        bounds.minX, bounds.minY, bounds.minZ,
                        bounds.maxX, bounds.maxY, bounds.maxZ,
                        camX, camY, camZ, maxHorizontalSq, maxVerticalBlocks)) {
            return false;
        }
        if (!featureEnabled) {
            return true;
        }
        EntityCategory category = categorize(entity);
        if (category == EntityCategory.SPECIAL || effectiveCategoryScale(category) >= 0.999D) {
            return true;
        }
        double boundsSize = bounds != null ? bounds.getSize() : 1.0D;
        if (!Double.isFinite(boundsSize) || boundsSize <= 0.0D) {
            boundsSize = 1.0D;
        }
        double baseViewDistance = boundsSize * 64.0D * Entity.getViewScale();
        double dx = entity.getX() - camX;
        double dy = entity.getY() - camY;
        double dz = entity.getZ() - camZ;
        return isWithinCategoryDistance(dx * dx + dy * dy + dz * dz, baseViewDistance, category);
    }

    public static void resetAll() {
        featureEnabled = true;
        useMaxEntityDistance = false;
        maxHorizontalBlocks = 64;
        maxHorizontalSq = 64.0D * 64.0D;
        maxVerticalBlocks = 32;
        distanceScale = 1.0D;
        manualScale = 1.0D;
        hostileScale = 1.0D;
        resetCategoryScales();
        exemptions = new Exemptions(Set.of(), Set.of());
    }
}
