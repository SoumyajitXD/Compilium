package io.compilium.benchmarkrecorder;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Deliberately neutral instrumentation. It neither reads nor transforms
 * Compilium and has no optimisation code. A driver writes phase markers and
 * frame timestamps to its own result directory; external analysis decides
 * acceptance and never accepts missing phase markers.
 */
@Mod(NeutralBenchmarkRecorder.MOD_ID)
public final class NeutralBenchmarkRecorder {
    public static final String MOD_ID = "neutralbenchmarkrecorder";

    public NeutralBenchmarkRecorder() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            NeutralRecorderSession.INSTANCE.tick();
        }
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            NeutralRecorderSession.INSTANCE.onFrame(System.nanoTime());
        }
    }

    @SubscribeEvent
    public void onShutdown(GameShuttingDownEvent event) {
        NeutralRecorderSession.INSTANCE.onShutdown();
    }
}
