package com.soumyajit.compilium;

import com.soumyajit.compilium.client.CompiliumClient;
import com.soumyajit.compilium.config.CompiliumConfig;
import com.soumyajit.compilium.optimization.FontWidthCacheRegistry;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.fml.DistExecutor;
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

    public Compilium(FMLJavaModLoadingContext modLoadingContext) {
        modLoadingContext.registerConfig(ModConfig.Type.CLIENT, CompiliumConfig.SPEC);
        modLoadingContext.getModEventBus().addListener(Compilium::onConfigEvent);
        modLoadingContext.getModEventBus().addListener(Compilium::onRegisterReloadListeners);
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> CompiliumClient::bootstrap);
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
