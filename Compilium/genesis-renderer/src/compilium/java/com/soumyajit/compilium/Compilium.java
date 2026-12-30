package com.soumyajit.compilium;

import com.mojang.logging.LogUtils;
import com.soumyajit.compilium.client.CompiliumClientBootstrap;
import com.soumyajit.compilium.config.ServerConfig;
import com.soumyajit.compilium.ml.CamlLifecycleEvent;
import com.soumyajit.compilium.ml.CamlPrediction;
import com.soumyajit.compilium.ml.ServerCamlPredictor;
import com.soumyajit.compilium.server.ServerCaieEngine;
import com.soumyajit.compilium.server.ServerLifecycleHandler;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkConstants;
import org.slf4j.Logger;

@Mod(Compilium.MOD_ID)
public final class Compilium {
    public static final String MOD_ID = "compilium";
    public static final String VERSION = "1.1.0";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Compilium() {
        LOGGER.info("Initializing Compilium {} on {} (integrated Embeddium-derived renderer, ImmediatelyFast, FerriteCore, ModernFix, CAML/CAIE; universal client/server)",
                VERSION, FMLEnvironment.dist);
        // All optimizations are local to the installation; no custom network protocol.
        ModLoadingContext.get().registerExtensionPoint(IExtensionPoint.DisplayTest.class,
                () -> new IExtensionPoint.DisplayTest(() -> NetworkConstants.IGNORESERVERONLY, (version, remoteIsServer) -> true));
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, ServerConfig.SPEC, ServerConfig.FILE_NAME);
        wireServerAdaptivePredictor();
        MinecraftForge.EVENT_BUS.register(ServerLifecycleHandler.instance());
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> CompiliumClientBootstrap::initialize);
    }

    /** Wires the isolated, zero-allocation server-side CAML predictor into ServerCaieEngine. */
    private static void wireServerAdaptivePredictor() {
        final ServerCamlPredictor predictor = new ServerCamlPredictor(40.0, 0.90, 1);
        final CamlPrediction scratch = new CamlPrediction();
        final ServerCaieEngine engine = ServerLifecycleHandler.engine();
        engine.setResetCallback(() -> predictor.onLifecycleEvent(CamlLifecycleEvent.SERVER_STOP));
        engine.setAdvisoryUpdater((tickMs, ewma, spread, entityP, chunkP, heapRatio, out) -> {
            boolean ok = predictor.observeAndPredictTick(tickMs, ewma, spread, entityP, chunkP, heapRatio, scratch);
            if (!ok || !scratch.isValid()) {
                return false;
            }
            out.fill(
                    true,
                    scratch.isInWarmup(),
                    scratch.isOutlier(),
                    scratch.isSustainedOverload(),
                    scratch.isTransientSpike(),
                    scratch.getPredictedTimeMs(),
                    scratch.getPredictedPressureRatio(),
                    scratch.getDeltaTrendMs(),
                    scratch.getConfidence(),
                    scratch.getCategory().name(),
                    scratch.getCategoryConfidence()
            );
            return true;
        });
    }
}
