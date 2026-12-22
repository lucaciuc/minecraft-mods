package com.lucaciuc.itemfinder.client.gui;

import com.lucaciuc.itemfinder.ItemFinderConfig;
import com.lucaciuc.itemfinder.ItemWireframeRenderer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Clean Mod Menu &amp; hotkey configuration screen for Item Finder by lucaciuc.
 */
public final class ItemFinderConfigScreen extends Screen {
    private final Screen parent;

    public ItemFinderConfigScreen() {
        this(null);
    }

    public ItemFinderConfigScreen(Screen parent) {
        super(Component.literal("Item Finder Settings"));
        this.parent = parent;
    }

    private static Component toggleLabel(String name, boolean value) {
        return Component.literal(name + ": ")
                .append(Component.literal(value ? "ON" : "OFF")
                        .withStyle(value ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    @Override
    protected void init() {
        super.init();
        int cx = this.width / 2;
        int startY = Math.max(36, this.height / 2 - 96);
        int colW = 148;
        int gap = 8;
        int leftX = cx - colW - gap / 2;
        int rightX = cx + gap / 2;

        // Row 1: Wireframe ON/OFF + Depth Peek ON/OFF
        this.addRenderableWidget(Button.builder(toggleLabel("Item Wireframes", ItemFinderConfig.enabled), b -> {
            ItemFinderConfig.enabled = !ItemFinderConfig.enabled;
            if (!ItemFinderConfig.enabled) ItemWireframeRenderer.clearTracked();
            ItemFinderConfig.saveAsync();
            b.setMessage(toggleLabel("Item Wireframes", ItemFinderConfig.enabled));
        }).bounds(leftX, startY, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Toggle ground item wireframe highlights (default key: I).")))
                .build());

        this.addRenderableWidget(Button.builder(toggleLabel("Through Walls", ItemFinderConfig.depthPeek), b -> {
            ItemFinderConfig.depthPeek = !ItemFinderConfig.depthPeek;
            ItemFinderConfig.saveAsync();
            b.setMessage(toggleLabel("Through Walls", ItemFinderConfig.depthPeek));
        }).bounds(rightX, startY, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Reversed-Z depth-peek pass so items hidden behind blocks glow softly (Iris compatible).")))
                .build());

        // Row 2: Color Mode + Filter Mode
        this.addRenderableWidget(Button.builder(Component.literal("Color: " + ItemFinderConfig.colorMode.label), b -> {
            ItemFinderConfig.colorMode = ItemFinderConfig.colorMode.next();
            ItemFinderConfig.saveAsync();
            b.setMessage(Component.literal("Color: " + ItemFinderConfig.colorMode.label));
        }).bounds(leftX, startY + 26, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Smart colors by rarity/category (Magenta=Epic, Cyan=Diamond/Rare, Gold=Enchanted/Emerald, Blue=Gear, Green=Food).")))
                .build());

        this.addRenderableWidget(Button.builder(Component.literal("Filter: " + ItemFinderConfig.filterMode.label), b -> {
            ItemFinderConfig.filterMode = ItemFinderConfig.filterMode.next();
            ItemFinderConfig.saveAsync();
            b.setMessage(Component.literal("Filter: " + ItemFinderConfig.filterMode.label));
        }).bounds(rightX, startY + 26, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Hide clutter blocks/seeds (Hide Junk) or show only gear & valuables (Valuable Only).")))
                .build());

        // Row 3: Max Range + Line Thickness
        this.addRenderableWidget(Button.builder(Component.literal("Range: " + ItemFinderConfig.maxRange + " blocks"), b -> {
            ItemFinderConfig.cycleRange();
            b.setMessage(Component.literal("Range: " + ItemFinderConfig.maxRange + " blocks"));
        }).bounds(leftX, startY + 52, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Maximum distance to highlight ground items (fades smoothly over last 25%).")))
                .build());

        this.addRenderableWidget(Button.builder(Component.literal("Lines: " + ItemFinderConfig.thickness.label), b -> {
            ItemFinderConfig.thickness = ItemFinderConfig.thickness.next();
            ItemFinderConfig.saveAsync();
            b.setMessage(Component.literal("Lines: " + ItemFinderConfig.thickness.label));
        }).bounds(rightX, startY + 52, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Wireframe edge thickness preset.")))
                .build());

        // Row 4: Despawn Warning Pulse + Valuable Pin
        this.addRenderableWidget(Button.builder(toggleLabel("Despawn Pulse", ItemFinderConfig.despawnPulse), b -> {
            ItemFinderConfig.despawnPulse = !ItemFinderConfig.despawnPulse;
            ItemFinderConfig.saveAsync();
            b.setMessage(toggleLabel("Despawn Pulse", ItemFinderConfig.despawnPulse));
        }).bounds(leftX, startY + 78, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Pulses coral-red/orange when an item is within 30 seconds of despawning.")))
                .build());

        this.addRenderableWidget(Button.builder(toggleLabel("Valuable Pin", ItemFinderConfig.valuablePin), b -> {
            ItemFinderConfig.valuablePin = !ItemFinderConfig.valuablePin;
            ItemFinderConfig.saveAsync();
            b.setMessage(toggleLabel("Valuable Pin", ItemFinderConfig.valuablePin));
        }).bounds(rightX, startY + 78, colW, 20)
                .tooltip(Tooltip.create(Component.literal("Draws a subtle vertical beacon tick above rare, enchanted, and expiring drops.")))
                .build());

        // Row 5: Action-bar notice
        this.addRenderableWidget(Button.builder(toggleLabel("Toggle HUD Message", ItemFinderConfig.showToggleMessage), b -> {
            ItemFinderConfig.showToggleMessage = !ItemFinderConfig.showToggleMessage;
            ItemFinderConfig.saveAsync();
            b.setMessage(toggleLabel("Toggle HUD Message", ItemFinderConfig.showToggleMessage));
        }).bounds(cx - 110, startY + 104, 220, 20)
                .tooltip(Tooltip.create(Component.literal("Shows an action-bar ON/OFF notice when pressing the toggle key.")))
                .build());

        this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> this.onClose())
                .bounds(cx - 100, startY + 138, 200, 20).build());
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor) {
        super.extractRenderState(extractor);
        extractor.centeredText(this.font, this.title, this.width / 2, 16, 0xFFFFFFFF);
    }
}
