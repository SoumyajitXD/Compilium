package me.jellysquid.mods.sodium;

import me.jellysquid.mods.sodium.client.SodiumClientMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkConstants;
import org.embeddedt.embeddium.api.EmbeddiumConstants;

/** Common compatibility entry point; the renderer is initialized only on the physical client. */
@Mod(EmbeddiumConstants.MODID)
public final class RendererMod {
    public RendererMod() {
        ModLoadingContext.get().registerExtensionPoint(IExtensionPoint.DisplayTest.class,
                () -> new IExtensionPoint.DisplayTest(() -> NetworkConstants.IGNORESERVERONLY, (version, remoteIsServer) -> true));
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> SodiumClientMod::initialize);
    }
}
