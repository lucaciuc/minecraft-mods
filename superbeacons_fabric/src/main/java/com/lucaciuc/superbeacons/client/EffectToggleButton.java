package com.lucaciuc.superbeacons.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Effect button supporting:
 * - Left-click: toggle effect ON/OFF
 * - Right-click (or Shift+Left-click): cycle per-effect level override (Global / I..Max)
 * Placed outside the mixin package so Mixin never blocks loading it.
 */
public final class EffectToggleButton extends Button.Plain {
    private final Runnable onSecondaryAction;

    public EffectToggleButton(
            int x,
            int y,
            int width,
            int height,
            Component message,
            Runnable onToggle,
            Runnable onCycleOverride
    ) {
        super(x, y, width, height, message, btn -> {
            if (Minecraft.getInstance().hasShiftDown()) {
                onCycleOverride.run();
            } else {
                onToggle.run();
            }
        }, DEFAULT_NARRATION);
        this.onSecondaryAction = onCycleOverride;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (this.active && this.visible && this.isMouseOver(event.x(), event.y()) && event.isRightMouse()) {
            this.playDownSound(Minecraft.getInstance().getSoundManager());
            this.onSecondaryAction.run();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }
}
