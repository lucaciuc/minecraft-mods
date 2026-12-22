package com.lucaciuc.durabilityhud;

import com.lucaciuc.durabilityhud.config.DurabilityHudConfig;
import com.lucaciuc.durabilityhud.gui.DurabilityHudEditorScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DurabilityHudModClient implements ClientModInitializer {
    public static final String MOD_ID = "durabilityhud";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static KeyMapping openEditorKey;

    @Override
    public void onInitializeClient() {
        DurabilityHudConfig.get();
        getOpenEditorKey();
        LOGGER.info("Durability HUD initialized.");
    }

    public static KeyMapping getOpenEditorKey() {
        if (openEditorKey == null) {
            KeyMapping.Category category = KeyMapping.Category.register(
                    Identifier.fromNamespaceAndPath(MOD_ID, "main")
            );
            openEditorKey = new KeyMapping(
                    "key.durabilityhud.open_editor",
                    InputConstants.KEY_F8,
                    category
            );
        }
        return openEditorKey;
    }

    public static void onClientTick(Minecraft client) {
        KeyMapping key = getOpenEditorKey();
        while (key.consumeClick()) {
            if (client.gui.screen() == null) {
                client.setScreenAndShow(new DurabilityHudEditorScreen(null));
            }
        }
    }

    public static void renderHud(GuiGraphicsExtractor graphics) {
        Minecraft client = Minecraft.getInstance();

        if (client.player == null || client.gui.hud.isHidden()) {
            return;
        }

        if (client.getDebugOverlay().showDebugScreen()) {
            return;
        }

        if (client.gui.screen() instanceof DurabilityHudEditorScreen) {
            return;
        }

        int screenWidth = client.getWindow().getGuiScaledWidth();
        int screenHeight = client.getWindow().getGuiScaledHeight();
        DurabilityHudRenderer.render(graphics, client, DurabilityHudConfig.get(), screenWidth, screenHeight, false);
    }
}
