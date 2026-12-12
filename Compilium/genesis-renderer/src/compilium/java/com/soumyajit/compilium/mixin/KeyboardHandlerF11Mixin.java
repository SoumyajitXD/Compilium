package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.extras.BorderlessFullscreenController;
import com.soumyajit.compilium.extras.DisplayOptions.BorderlessAttachMode;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts F11 fullscreen key when {@code extras.borderlessAttachModeF11} is ATTACH or REPLACE.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerF11Mixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void compilium$handleF11(long windowPointer, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow() == null || windowPointer != mc.getWindow().getWindow()) {
            return;
        }
        if (key == GLFW.GLFW_KEY_F11 && action == GLFW.GLFW_PRESS) {
            BorderlessAttachMode mode = BorderlessAttachMode.parse(
                    CompiliumConfigService.effectiveOrDefaults().borderlessAttachModeF11());
            if (BorderlessFullscreenController.handleF11Press(mode)) {
                ci.cancel();
            }
        }
    }
}
