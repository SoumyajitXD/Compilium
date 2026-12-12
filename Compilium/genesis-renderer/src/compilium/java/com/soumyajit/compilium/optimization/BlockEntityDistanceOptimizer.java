package com.soumyajit.compilium.optimization;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Zero-allocation BlockEntity distance check matching {@code Vec3.atCenterOf(pos).closerThan(cameraPos, viewDistance)}
 * with optional adaptive distance scaling.
 */
public final class BlockEntityDistanceOptimizer {
    private static volatile boolean enabled;
    private static volatile double distanceScale = 1.0D;
    // Zero means no manual cap. Renderer-specific view distance still applies.
    private static volatile int manualDistanceCap;
    private static volatile boolean useMaxBlockEntityDistance;
    private static volatile int maxHorizontalBlocks = 64;
    private static volatile double maxHorizontalSq = 64.0D * 64.0D;
    private static volatile int maxVerticalBlocks = 32;
    private record Exemptions(Set<ResourceLocation> types, Set<String> namespaces) { }
    private static volatile Exemptions exemptions = new Exemptions(Set.of(), Set.of());
    private static final AtomicLong AVOIDED_ALLOCATIONS = new AtomicLong();

    private static final ClassValue<Boolean> DEFAULT_SHOULD_RENDER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!BlockEntityRenderer.class.isAssignableFrom(type)) return Boolean.FALSE;
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                if (hasCustomShouldRender(c)) {
                    return Boolean.FALSE;
                }
            }
            return Boolean.TRUE;
        }
    };

    private BlockEntityDistanceOptimizer() { }

    public static boolean usesDefaultShouldRender(Class<?> rendererClass) {
        return rendererClass != null && DEFAULT_SHOULD_RENDER.get(rendererClass);
    }

    // Modded renderers can inherit an override from an interface, not just a superclass.
    // Only the vanilla interface itself is allowed to declare the default implementation.
    private static boolean hasCustomShouldRender(Class<?> type) {
        if (type == BlockEntityRenderer.class) return false;
        if (declaresMethod(type, "m_142756_", BlockEntity.class, Vec3.class)
                || declaresMethod(type, "shouldRender", BlockEntity.class, Vec3.class)) return true;
        for (Class<?> parent : type.getInterfaces()) {
            if (hasCustomShouldRender(parent)) return true;
        }
        return false;
    }

    private static boolean declaresMethod(Class<?> clazz, String name, Class<?>... params) {
        try {
            clazz.getDeclaredMethod(name, params);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    public static void setEnabled(boolean value) { enabled = value; }
    public static boolean isEnabled() { return enabled; }

    /** Sets the adaptive BlockEntity view-distance scale, clamped to [0.25, 1.0]. */
    public static void setDistanceScale(double scale) {
        if (Double.isNaN(scale)) {
            distanceScale = 1.0D;
            return;
        }
        distanceScale = Math.max(0.25D, Math.min(1.0D, scale));
    }

    public static double distanceScale() { return distanceScale; }
    public static void resetDistanceScale() { distanceScale = 1.0D; }
    public static void setManualDistanceCap(int blocks) { manualDistanceCap = Math.max(0, Math.min(256, blocks)); }
    public static void setManualDistanceCapIfAllowed(int blocks, boolean allowed) {
        setManualDistanceCap(allowed ? blocks : 0);
    }
    public static int manualDistanceCap() { return manualDistanceCap; }

    public static void setMaxDistanceCulling(boolean enabled, int horizontalBlocks, int verticalBlocks) {
        int h = Math.max(16, Math.min(256, horizontalBlocks));
        int v = Math.max(16, Math.min(256, verticalBlocks));
        maxHorizontalBlocks = h;
        maxHorizontalSq = (double) h * (double) h;
        maxVerticalBlocks = v;
        useMaxBlockEntityDistance = enabled;
    }

    public static boolean isMaxDistanceCullingEnabled() { return useMaxBlockEntityDistance; }
    public static int maxHorizontalBlocks() { return maxHorizontalBlocks; }
    public static int maxVerticalBlocks() { return maxVerticalBlocks; }

    /**
     * Zero-allocation horizontal (XZ squared) and vertical (|Y|) block-entity center check.
     */
    public static boolean isWithinHorizontalVertical(
            int bx, int by, int bz,
            double camX, double camY, double camZ
    ) {
        double dy = Math.abs((by + 0.5D) - camY);
        if (dy > maxVerticalBlocks) {
            return false;
        }
        double dx = (bx + 0.5D) - camX;
        double dz = (bz + 0.5D) - camZ;
        return (dx * dx + dz * dz) <= maxHorizontalSq;
    }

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
        if (entries != null) for (String entry : entries) {
            if (++count > 1024) break;
            if (entry == null || entry.length() > 256) continue;
            if (entry.endsWith(":*")) {
                String namespace = entry.substring(0, entry.length() - 2);
                ResourceLocation probe = ResourceLocation.tryParse(namespace + ":probe");
                if (probe != null && !namespace.isEmpty() && probe.getNamespace().equals(namespace)) namespaces.add(namespace);
            } else if (entry.indexOf(':') > 0) {
                ResourceLocation id = ResourceLocation.tryParse(entry);
                if (id != null && !id.getPath().isEmpty()) types.add(id);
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

    public static void recordAvoidedAllocation() { AVOIDED_ALLOCATIONS.incrementAndGet(); }
    public static long avoidedAllocations() { return AVOIDED_ALLOCATIONS.get(); }
    public static void resetCounters() { AVOIDED_ALLOCATIONS.set(0L); }

    /**
     * Returns {@code true} iff the center of block {@code (bx, by, bz)} is strictly closer than
     * the effective view distance to {@code (camX, camY, camZ)}.
     */
    public static boolean isWithinDistance(int bx, int by, int bz, double camX, double camY, double camZ, int viewDistance) {
        if (viewDistance <= 0) {
            return false;
        }
        double dx = (bx + 0.5D) - camX;
        double dy = (by + 0.5D) - camY;
        double dz = (bz + 0.5D) - camZ;
        double scale = distanceScale;
        double eff = scale < 0.999D ? viewDistance * scale : viewDistance;
        int cap = manualDistanceCap;
        if (cap > 0) eff = Math.min(eff, cap);
        return (dx * dx + dy * dy + dz * dz) < (eff * eff);
    }
}
