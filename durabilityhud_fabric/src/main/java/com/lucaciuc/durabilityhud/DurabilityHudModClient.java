package com.lucaciuc.durabilityhud;

import com.lucaciuc.durabilityhud.config.DurabilityHudConfig;
import com.lucaciuc.durabilityhud.gui.DurabilityHudEditorScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.Supplier;

public class DurabilityHudModClient implements ClientModInitializer {
    public static final String MOD_ID = "durabilityhud";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static KeyMapping openEditorKey;

    /** The counters that are on screen now, each as {x, y, width, height}. */
    private static List<int[]> shownBoxes = List.of();

    @Override
    public void onInitializeClient() {
        DurabilityHudConfig.get();
        getOpenEditorKey();
        // Other HUD mods can read this to stay clear of the counters. Trade Predictor does.
        FabricLoader.getInstance().getObjectShare().put("durabilityhud:shown_boxes", (Supplier<List<int[]>>) () -> shownBoxes);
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
        shownBoxes = List.of();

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
        shownBoxes = DurabilityHudRenderer.render(graphics, client, DurabilityHudConfig.get(), screenWidth, screenHeight, false)
                .stream().map(box -> new int[]{box.x(), box.y(), box.width(), box.height()}).toList();
    }
}
