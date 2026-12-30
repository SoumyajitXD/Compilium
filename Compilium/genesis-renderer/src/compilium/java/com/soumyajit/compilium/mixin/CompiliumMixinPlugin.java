package com.soumyajit.compilium.mixin;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Gates Compilium mixins by physical client distribution and detected mod compatibility
 * before target classes are loaded.
 */
public final class CompiliumMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("Compilium/Mixin");
    private static volatile boolean isClient;
    private static volatile boolean oculusLoaded;
    private static volatile boolean immediatelyFastLoaded;
    private static volatile boolean modernFixLoaded;
    private static volatile boolean ferriteCoreLoaded;
    private static volatile boolean entityCullingLoaded;
    private static volatile boolean emfLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        isClient = FMLLoader.getDist() == Dist.CLIENT;
        LoadingModList mods = FMLLoader.getLoadingModList();
        oculusLoaded = mods.getModFileById("oculus") != null;
        immediatelyFastLoaded = mods.getModFileById("immediatelyfast") != null;
        modernFixLoaded = mods.getModFileById("modernfix") != null;
        ferriteCoreLoaded = mods.getModFileById("ferritecore") != null;
        entityCullingLoaded = mods.getModFileById("entityculling") != null;
        emfLoaded = mods.getModFileById("entity_model_features") != null || mods.getModFileById("emf") != null;
        boolean conflictingExtras = mods.getModFileById("sodiumextras") != null
                || mods.getModFileById("embeddium_extra") != null
                || mods.getModFileById("rubidium_extra") != null
                || mods.getModFileById("chloride") != null;
        if (conflictingExtras) {
            LOGGER.error("Unsupported standalone Extras/Chloride mod detected alongside Compilium. Remove sodiumextras/embeddium_extra/rubidium_extra/chloride.");
        }
        LOGGER.info(
            "Compilium mixin plugin initialized (client={}, oculus={}, immediatelyFast={}, modernFix={}, ferriteCore={}, entityCulling={}, emf={}).",
            isClient, oculusLoaded, immediatelyFastLoaded, modernFixLoaded, ferriteCoreLoaded, entityCullingLoaded, emfLoaded
        );
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!isClient) {
            return false;
        }
        if (entityCullingLoaded && mixinClassName.endsWith(".EntityRendererCullingMixin")) {
            return false;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    public static boolean isOculusLoaded() { return oculusLoaded; }
    public static boolean isImmediatelyFastLoaded() { return immediatelyFastLoaded; }
    public static boolean isModernFixLoaded() { return modernFixLoaded; }
    public static boolean isFerriteCoreLoaded() { return ferriteCoreLoaded; }
    public static boolean isEntityCullingLoaded() { return entityCullingLoaded; }
    public static boolean isEmfLoaded() { return emfLoaded; }
}
