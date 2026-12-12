package com.soumyajit.compilium;

import com.soumyajit.compilium.client.CompiliumClient;
import com.soumyajit.compilium.config.CompiliumConfig;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.ConfigBackup;
import net.minecraftforge.fml.loading.FMLPaths;
import java.io.IOException;
import com.soumyajit.compilium.optimization.FontWidthCacheRegistry;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

@Mod(Compilium.MOD_ID)
public final class Compilium {
    public static final String MOD_ID = "compilium";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Compilium() {
        FMLJavaModLoadingContext modLoadingContext = FMLJavaModLoadingContext.get();
        // Preserve legacy and unknown values before Forge validates the file, then
        // initialize the single authoritative Compilium configuration service.
        try {
            ConfigBackup.preserve(FMLPaths.CONFIGDIR.get().resolve("compilium-client.toml"));
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot protect the existing Compilium configuration before Forge loading", failure);
        }
        CompiliumConfigService service = CompiliumConfigService.initializeGlobal(FMLPaths.CONFIGDIR.get());
        if (service.startupReport().migratedFromLegacy()) {
            LOGGER.info("Compilium configuration migrated: {}", service.startupReport().migrationSummary());
        }
        if (!service.startupReport().errorMessage().isEmpty()) {
            LOGGER.warn("Compilium configuration startup notice: {}", service.startupReport().errorMessage());
        }
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, CompiliumConfig.SPEC);
        modLoadingContext.getModEventBus().addListener(Compilium::onConfigEvent);
        modLoadingContext.getModEventBus().addListener(Compilium::onRegisterReloadListeners);
        modLoadingContext.getModEventBus().addListener(Compilium::onRegisterGuiOverlays);
        modLoadingContext.getModEventBus().addListener(Compilium::onRegisterKeyMappings);
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> CompiliumClient::bootstrap);
    }

    private static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CompiliumClient.onRegisterGuiOverlays(event));
    }

    private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CompiliumClient.onRegisterKeyMappings(event));
    }

    private static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) rm -> {
            FontWidthCacheRegistry.invalidateAll();
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> CompiliumClient::onResourceReload);
        });
    }

    /** The mod event bus is common-side; only the client handler needs client classes. */
    private static void onConfigEvent(ModConfigEvent event) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CompiliumClient.onConfigEvent(event));
    }
}
