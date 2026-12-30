package com.soumyajit.compilium.client;

import com.soumyajit.compilium.Compilium;
import com.soumyajit.compilium.config.CompiliumConfig;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.ConfigBackup;
import com.soumyajit.compilium.optimization.FontWidthCacheRegistry;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import java.io.IOException;

/** Physical-client-only event and configuration registration. */
public final class CompiliumClientBootstrap {
    private CompiliumClientBootstrap() {}

    public static void initialize() {
        // Preserve legacy and unknown values before Forge validates the file, then
        // initialize the single authoritative Compilium configuration service.
        try {
            ConfigBackup.preserve(FMLPaths.CONFIGDIR.get().resolve("compilium-client.toml"));
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot protect the existing Compilium configuration before Forge loading", failure);
        }
        CompiliumConfigService service = CompiliumConfigService.initializeGlobal(FMLPaths.CONFIGDIR.get());
        if (service.startupReport().migratedFromLegacy()) {
            Compilium.LOGGER.info("Compilium configuration migrated: {}", service.startupReport().migrationSummary());
        }
        if (!service.startupReport().errorMessage().isEmpty()) {
            Compilium.LOGGER.warn("Compilium configuration startup notice: {}", service.startupReport().errorMessage());
        }
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, CompiliumConfig.SPEC);
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        bus.addListener(CompiliumClient::onConfigEvent);
        bus.addListener(CompiliumClientBootstrap::onRegisterReloadListeners);
        bus.addListener(CompiliumClient::onRegisterGuiOverlays);
        bus.addListener(CompiliumClient::onRegisterKeyMappings);
        CompiliumClient.bootstrap();
    }

    private static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) rm -> {
            FontWidthCacheRegistry.invalidateAll();
            malte0811.ferritecore.impl.Deduplicator.clearCaches();
            CompiliumClient.onResourceReload();
        });
    }
}
