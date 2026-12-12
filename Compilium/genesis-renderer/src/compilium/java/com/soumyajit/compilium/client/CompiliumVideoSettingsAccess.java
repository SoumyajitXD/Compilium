package com.soumyajit.compilium.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ScreenEvent;
import org.embeddedt.embeddium.gui.EmbeddiumVideoOptionsScreen;

/** Entry point for the existing dashboard from Embeddium's current video screen. */
final class CompiliumVideoSettingsAccess {
    private CompiliumVideoSettingsAccess() { }

    static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof EmbeddiumVideoOptionsScreen screen)
                || screen.width < 320 || screen.height < 400) return;

        event.addListener(Button.builder(Component.translatable("compilium.settings.open_dashboard"), button -> {
            // Embeddium uses this predicate to prevent leaving while options are pending.
            if (screen.shouldCloseOnEsc()) Minecraft.getInstance().setScreen(new CompiliumConfigScreen(screen));
        }).bounds(screen.width - 110, 2, 108, 20)
                .tooltip(Tooltip.create(Component.translatable("compilium.settings.open_dashboard_help")))
                .build());
    }
}
