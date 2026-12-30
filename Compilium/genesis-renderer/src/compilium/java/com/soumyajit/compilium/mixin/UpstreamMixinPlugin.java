package com.soumyajit.compilium.mixin;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

/** Executes during Mixin selection, before integrated components can transform targets. */
public final class UpstreamMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("Compilium/Upstream");
    private static final List<String> MONITORED_MODS = List.of("immediatelyfast", "ferritecore", "modernfix", "oculus", "iris");
    private static volatile UpstreamFeaturePolicy startupPolicy;
    private volatile UpstreamFeaturePolicy policy;

    private static synchronized UpstreamFeaturePolicy getPolicy() {
        if (startupPolicy != null) return startupPolicy;
        Set<String> installed = new HashSet<>();
        LoadingModList mods = FMLLoader.getLoadingModList();
        Dist dist = FMLLoader.getDist();
        boolean client = dist == Dist.CLIENT;
        if (mods == null || dist == null) {
            LOGGER.error("Mod discovery or dist unavailable during Compilium upstream selection (mods={}, dist={}). Disabling integrated modules (restart required).", mods != null, dist);
            installed.addAll(List.of("immediatelyfast", "ferritecore", "modernfix"));
        } else {
            for (String id : MONITORED_MODS) {
                if (mods.getModFileById(id) != null) {
                    installed.add(id);
                    LOGGER.info("Detected standalone compatibility mod '{}'; applying Compilium upstream conflict policy (restart required to change).", id);
                }
            }
        }

        Properties properties = new Properties();
        Path configDir = FMLPaths.CONFIGDIR.get();
        if (configDir == null) {
            LOGGER.warn("Config directory unavailable during Compilium upstream selection; disabling integrated modules for this startup (restart required).");
            installed.addAll(List.of("immediatelyfast", "ferritecore", "modernfix"));
        } else {
            Path file = configDir.resolve("compilium-upstream.properties");
            try {
                if (Files.notExists(file)) {
                    var contents = new StringBuilder("# Compilium source-integrated optimization settings (restart required)\n");
                    new TreeMap<>(UpstreamFeaturePolicy.defaults()).forEach((k, v) -> contents.append(k).append('=').append(v).append('\n'));
                    if (file.getParent() != null) {
                        Files.createDirectories(file.getParent());
                    }
                    Files.writeString(file, contents, StandardOpenOption.CREATE_NEW);
                }
                try (Reader reader = Files.newBufferedReader(file)) {
                    properties.load(reader);
                }
            } catch (IOException | IllegalArgumentException failure) {
                LOGGER.warn("Unable to read integrated optimization preferences; disabling integrated modules for this startup (restart required)", failure);
                installed.addAll(List.of("immediatelyfast", "ferritecore", "modernfix"));
            }
        }
        startupPolicy = new UpstreamFeaturePolicy(properties, client, installed);
        LOGGER.info("Integrated optimization selection initialized (restart required for config changes); side={}, installed compatibility mods={}, summary=[{}]",
                client ? "client" : "server", installed, startupPolicy.summary());
        return startupPolicy;
    }

    /** Status of restart-time selection, not a measurement of performance benefit. */
    public static String selectionSummary() {
        UpstreamFeaturePolicy current = startupPolicy;
        return current == null ? "Upstream selection pending" : current.summary();
    }

    /** Read-only snapshot of effective upstream feature states; safe before initialization and in tests. */
    public static Map<String, Boolean> effectiveFeatureStates() {
        UpstreamFeaturePolicy current = startupPolicy;
        return current == null ? Map.of() : current.effectiveStates();
    }

    /** Read-only set of detected standalone compatibility mods; safe before initialization and in tests. */
    public static Set<String> installedCompatMods() {
        UpstreamFeaturePolicy current = startupPolicy;
        return current == null ? Set.of() : current.installedCompatMods();
    }

    /** Formatted status report suitable for diagnostics, server logs, and config reports. */
    public static String statusReport() {
        UpstreamFeaturePolicy current = startupPolicy;
        if (current == null) {
            return "Upstream selection pending (restart-time policy not initialized)";
        }
        return "side=" + (current.isClient() ? "client" : "server")
                + ", summary=[" + current.summary() + "]"
                + ", compatMods=" + current.installedCompatMods()
                + ", restartRequired=true";
    }

    public static boolean isFeatureEnabled(String key, boolean defaultValue) {
        UpstreamFeaturePolicy current = startupPolicy;
        return current == null ? defaultValue : current.enabledFeature(key);
    }

    @Override public void onLoad(String mixinPackage) { policy = getPolicy(); }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        UpstreamFeaturePolicy active = policy != null ? policy : getPolicy();
        policy = active;
        boolean enabled = active.enabled(mixinClassName);
        LOGGER.info("Integrated optimization {} (target={}): {} (restart required to change)",
                mixinClassName, targetClassName, enabled ? "enabled" : "disabled");
        return enabled;
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
