package com.soumyajit.compilium.client;

import com.soumyajit.compilium.optimization.EntityDistanceOptimizer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Interactive editor for {@code namespace:path} and {@code namespace:*} distance-exemption lists.
 * Can be instantiated for either Entity exemptions or Block Entity exemptions.
 */
public final class CompiliumExemptionScreen extends Screen {
    private final Screen parent;
    private final ForgeConfigSpec.ConfigValue<List<? extends String>> configValue;
    private final Consumer<List<String>> onSaveReload;
    private final Predicate<String> syntaxValidator;
    private final List<String> entries = new ArrayList<>();

    private EditBox inputBox;
    private int page;
    private int x;
    private int rowWidth;
    private int listTop;
    private int rows;
    private String statusText = "";
    private int statusColor = 0xAAAAAA;

    public CompiliumExemptionScreen(
            Screen parent,
            Component title,
            ForgeConfigSpec.ConfigValue<List<? extends String>> configValue,
            Consumer<List<String>> onSaveReload) {
        this(parent, title, configValue, onSaveReload, EntityDistanceOptimizer::isValidExemptionSyntax);
    }

    public CompiliumExemptionScreen(
            Screen parent,
            Component title,
            ForgeConfigSpec.ConfigValue<List<? extends String>> configValue,
            Consumer<List<String>> onSaveReload,
            Predicate<String> syntaxValidator) {
        super(title);
        this.parent = parent;
        this.configValue = Objects.requireNonNull(configValue, "configValue");
        this.onSaveReload = onSaveReload;
        this.syntaxValidator = syntaxValidator != null ? syntaxValidator : EntityDistanceOptimizer::isValidExemptionSyntax;
        List<? extends String> initial = configValue.get();
        if (initial != null) {
            for (String s : initial) {
                if (s != null && !s.isBlank() && !entries.contains(s)) {
                    entries.add(s);
                }
            }
        }
    }

    @Override
    protected void init() {
        rowWidth = Math.max(160, Math.min(360, width - 24));
        x = (width - rowWidth) / 2;
        int inputY = 30;
        int addWidth = 60;

        String prevInput = inputBox != null ? inputBox.getValue() : "";
        inputBox = new EditBox(font, x, inputY, rowWidth - addWidth - 4, 20, Component.literal("Exemption ID"));
        inputBox.setMaxLength(256);
        inputBox.setHint(Component.literal("namespace:path or namespace:*"));
        inputBox.setValue(prevInput);
        addRenderableWidget(inputBox);

        addRenderableWidget(Button.builder(Component.literal("Add"), b -> tryAddEntry())
                .bounds(x + rowWidth - addWidth, inputY, addWidth, 20)
                .build());

        listTop = 72;
        rows = Math.max(1, (height - listTop - 54) / 22);
        int pages = Math.max(1, (entries.size() + rows - 1) / rows);
        page = Math.max(0, Math.min(page, pages - 1));

        int start = page * rows;
        int end = Math.min(entries.size(), start + rows);
        int removeWidth = 60;
        for (int i = start; i < end; i++) {
            int idx = i;
            int y = listTop + (i - start) * 22;
            addRenderableWidget(Button.builder(Component.literal("Remove"), b -> removeEntry(idx))
                    .bounds(x + rowWidth - removeWidth, y, removeWidth, 20)
                    .build());
        }

        int bottomControlsY = height - 48;
        int third = (rowWidth - 8) / 3;
        Button prevBtn = Button.builder(Component.literal("< Prev"), b -> {
            page = Math.floorMod(page - 1, pages);
            rebuildWidgets();
        }).bounds(x, bottomControlsY, third, 20).build();
        prevBtn.active = pages > 1;
        addRenderableWidget(prevBtn);

        Button nextBtn = Button.builder(Component.literal("Next >"), b -> {
            page = (page + 1) % pages;
            rebuildWidgets();
        }).bounds(x + third + 4, bottomControlsY, third, 20).build();
        nextBtn.active = pages > 1;
        addRenderableWidget(nextBtn);

        Button clearBtn = Button.builder(Component.literal("Clear All"), b -> clearAll())
                .bounds(x + 2 * (third + 4), bottomControlsY, third, 20).build();
        clearBtn.active = !entries.isEmpty();
        addRenderableWidget(clearBtn);

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> saveAndClose())
                .bounds(x, height - 24, rowWidth, 20)
                .build());
    }

    private void tryAddEntry() {
        String candidate = inputBox.getValue().trim();
        if (!syntaxValidator.test(candidate)) {
            statusText = "Invalid syntax. Expected namespace:path or namespace:*";
            statusColor = 0xFF5555;
            return;
        }
        if (entries.contains(candidate)) {
            statusText = "Entry already present: " + candidate;
            statusColor = 0xFFAA00;
            return;
        }
        if (entries.size() >= 1024) {
            statusText = "Maximum exemption limit (1024) reached";
            statusColor = 0xFF5555;
            return;
        }
        entries.add(candidate);
        inputBox.setValue("");
        statusText = "Added: " + candidate;
        statusColor = 0x55FF55;
        page = Math.max(0, (entries.size() - 1) / Math.max(1, rows));
        rebuildWidgets();
    }

    private void removeEntry(int index) {
        if (index >= 0 && index < entries.size()) {
            String removed = entries.remove(index);
            statusText = "Removed: " + removed;
            statusColor = 0xAAAAAA;
            rebuildWidgets();
        }
    }

    private void clearAll() {
        entries.clear();
        page = 0;
        statusText = "Cleared all exemptions";
        statusColor = 0xAAAAAA;
        rebuildWidgets();
    }

    private void saveAndClose() {
        List<String> saved = List.copyOf(entries);
        configValue.set(saved);
        configValue.save();
        if (onSaveReload != null) {
            onSaveReload.accept(saved);
        }
        onClose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == 257 || keyCode == 335) && inputBox != null && inputBox.isFocused()) {
            tryAddEntry();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
        if (!statusText.isEmpty()) {
            graphics.drawString(font, statusText, x, 56, statusColor);
        } else {
            int pages = Math.max(1, (entries.size() + rows - 1) / rows);
            graphics.drawString(font,
                    String.format("Entries: %d (Page %d/%d)", entries.size(), page + 1, pages),
                    x, 56, 0xAAAAAA);
        }
        super.render(graphics, mouseX, mouseY, partialTick);

        int start = page * rows;
        int end = Math.min(entries.size(), start + rows);
        if (entries.isEmpty()) {
            graphics.drawCenteredString(font, "No exemptions configured.", width / 2, listTop + 12, 0x888888);
        } else {
            for (int i = start; i < end; i++) {
                int y = listTop + (i - start) * 22 + 6;
                graphics.drawString(font, entries.get(i), x + 4, y, 0xFFFFFF);
            }
        }
    }
}
