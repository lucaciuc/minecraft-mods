package com.fullbright.client.gui;

import com.fullbright.FullbrightState;
import com.fullbright.client.compat.DynamicLightsCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class FullbrightConfigScreen extends Screen {
    private final Screen parent;

    public FullbrightConfigScreen() {
        this(null);
    }

    public FullbrightConfigScreen(Screen parent) {
        super(Component.literal("Fullbright Settings"));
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
        int startY = Math.max(44, this.height / 2 - 58);

        Button enabledBtn = Button.builder(toggleLabel("Fullbright", FullbrightState.enabled), button -> {
            FullbrightState.toggle();
            button.setMessage(toggleLabel("Fullbright", FullbrightState.enabled));
        }).bounds(cx - 110, startY, 220, 20).build();
        enabledBtn.setTooltip(Tooltip.create(Component.literal(
                "Toggles pure-white True Fullbright (skips lightmap rebuilds while ON for max FPS).")));
        this.addRenderableWidget(enabledBtn);

        Button darknessBtn = Button.builder(toggleLabel("Clear Darkness & Boss Fog", FullbrightState.clearDarknessEffects), button -> {
            FullbrightState.toggleClearDarkness();
            button.setMessage(toggleLabel("Clear Darkness & Boss Fog", FullbrightState.clearDarknessEffects));
        }).bounds(cx - 110, startY + 26, 220, 20).build();
        darknessBtn.setTooltip(Tooltip.create(Component.literal(
                "Clears Warden Darkness (lightmap, 15-block fog wall, & sky block), Blindness fog & sky block,\n"
                        + "and Wither boss fog & darkening. Also enables zero-update static lightmap caching.")));
        this.addRenderableWidget(darknessBtn);

        boolean ldlPresent = DynamicLightsCompat.isPresent();
        Button ldlBtn = Button.builder(
                ldlPresent
                        ? toggleLabel("Pause Dynamic Lights", FullbrightState.pauseDynamicLights)
                        : Component.literal("Pause Dynamic Lights: N/A").withStyle(ChatFormatting.GRAY),
                button -> {
                    FullbrightState.togglePauseDynamicLights();
                    button.setMessage(toggleLabel("Pause Dynamic Lights", FullbrightState.pauseDynamicLights));
                }
        ).bounds(cx - 110, startY + 52, 220, 20).build();
        ldlBtn.active = ldlPresent;
        ldlBtn.setTooltip(Tooltip.create(Component.literal(
                ldlPresent
                        ? "Pauses LambDynamicLights chunk rebuilds while Fullbright is ON in-world.\n"
                                + "Automatically stays active if Iris shaders are enabled, and never modifies lambdynlights.toml."
                        : "LambDynamicLights is not installed.")));
        this.addRenderableWidget(ldlBtn);

        Button msgBtn = Button.builder(toggleLabel("Toggle HUD Message", FullbrightState.showToggleMessage), button -> {
            FullbrightState.toggleShowMessage();
            button.setMessage(toggleLabel("Toggle HUD Message", FullbrightState.showToggleMessage));
        }).bounds(cx - 110, startY + 78, 220, 20).build();
        msgBtn.setTooltip(Tooltip.create(Component.literal(
                "Shows an action-bar ON/OFF notice when pressing the Fullbright toggle key.")));
        this.addRenderableWidget(msgBtn);

        this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> this.onClose())
                .bounds(cx - 100, startY + 112, 200, 20).build());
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
        extractor.centeredText(this.font, this.title, this.width / 2, 20, 0xFFFFFFFF);
    }
}
