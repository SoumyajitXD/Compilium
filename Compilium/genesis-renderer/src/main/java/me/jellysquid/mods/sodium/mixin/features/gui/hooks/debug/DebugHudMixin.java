package me.jellysquid.mods.sodium.mixin.features.gui.hooks.debug;

import com.google.common.collect.Lists;
import com.soumyajit.compilium.diagnostics.DebugInfoPresentation;
import me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer;
import me.jellysquid.mods.sodium.client.util.MathUtil;
import me.jellysquid.mods.sodium.client.util.NativeBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraftforge.fml.ModList;
import org.embeddedt.embeddium_integrity.MixinTaintDetector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;


@Mixin(DebugScreenOverlay.class)
public abstract class DebugHudMixin {
    @Redirect(method = "getSystemInformation", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Lists;newArrayList([Ljava/lang/Object;)Ljava/util/ArrayList;", remap = false))
    private ArrayList<String> redirectRightTextEarly(Object[] elements) {
        ArrayList<String> strings = Lists.newArrayList((String[]) elements);
        String version = ModList.get().getModContainerById("compilium")
                .map(container -> container.getModInfo().getVersion().toString()).orElse("unknown");
        boolean reduced = Minecraft.getInstance().showOnlyReducedInfo();
        var renderer = reduced ? null : SodiumWorldRenderer.instanceNullable();
        String adaptiveStatus = null;
        String shaderStatus = null;
        if (!reduced) {
            var diag = com.soumyajit.compilium.client.CompiliumClient.diagnosticSnapshot();
            var cfg = com.soumyajit.compilium.config.CompiliumConfigService.effectiveOrDefaults();
            String profile = cfg != null ? cfg.performanceProfile() : "UNKNOWN";
            adaptiveStatus = "Compilium: " + profile + " | CAIE " + diag.controllerState();
            if (org.embeddedt.embeddium.render.ShaderModBridge.isShaderModPresent()) {
                shaderStatus = "Shaders: " + (org.embeddedt.embeddium.render.ShaderModBridge.areShadersEnabled() ? "Active" : "Installed (Off)");
            }
        }
        DebugInfoPresentation.appendRendererSection(strings, version,
                MixinTaintDetector.getTaintingMods(), reduced,
                adaptiveStatus, shaderStatus,
                renderer == null ? java.util.List.of() : renderer.getDebugStrings());
        if (reduced) return strings;
        for (int i = 0; i < strings.size(); i++) {
            String str = strings.get(i);

            if (str.startsWith("Allocated:")) {
                strings.add(i + 1, getNativeMemoryString());

                break;
            }
        }

        return strings;
    }

    @Unique
    private static String getNativeMemoryString() {
        return "JVM non-heap + native buffers: " + MathUtil.toMib(getNativeMemoryUsage()) + " MiB";
    }

    @Unique
    private static long getNativeMemoryUsage() {
        return ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage().getUsed() + NativeBuffer.getTotalAllocated();
    }
}
