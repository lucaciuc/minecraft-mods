package com.oresglow;

import com.mojang.blaze3d.platform.InputConstants;
import com.oresglow.client.OresglowAmbientTracker;
import com.oresglow.client.OresglowLightCache;
import com.oresglow.client.gui.OresglowConfigScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class OresglowClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("oresglow", "main"));

    private static KeyMapping toggleKey;

    @Override
    public void onInitializeClient() {
        OresglowState.load();
        OresglowCache.rebuild();

        // Default 'U' key (free — zero conflicts with vanilla or existing mods).
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.oresglow.toggle",
                InputConstants.KEY_U,
                CATEGORY
        ));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> OresglowLightCache.clear());
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> OresglowLightCache.onChunkUnload(
                chunk.getPos().x(), chunk.getPos().z(), level.getMinSectionY(), level.getMaxSectionY()
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            OresglowAmbientTracker.onClientTick(client);
            while (toggleKey.consumeClick()) {
                boolean shiftDown = InputConstants.isKeyDown(InputConstants.KEY_LSHIFT)
                        || InputConstants.isKeyDown(InputConstants.KEY_RSHIFT);
                if (shiftDown) {
                    client.gui.setScreen(new OresglowConfigScreen(client.gui.screen()));
                } else {
                    OresglowState.enabled = !OresglowState.enabled;
                    OresglowState.save();
                    applyAndRebuildChunks();
                    if (client.player != null) {
                        String modeStr = OresglowState.radiantMode ? "Radiant" : "Self-Lit";
                        Component msg = OresglowState.enabled
                                ? Component.literal("Oresglow: ").withStyle(ChatFormatting.GRAY)
                                        .append(Component.literal("ON (" + modeStr + " Lvl " + OresglowState.glowLevel + ")").withStyle(ChatFormatting.GREEN))
                                : Component.literal("Oresglow: ").withStyle(ChatFormatting.GRAY)
                                        .append(Component.literal("OFF").withStyle(ChatFormatting.RED));
                        client.player.sendOverlayMessage(msg);
                    }
                }
            }
        });
    }

    public static void applyAndRebuildChunks() {
        OresglowCache.rebuild();
        OresglowLightCache.clear();
        Minecraft client = Minecraft.getInstance();
        if (client.levelRenderer != null && client.level != null) {
            client.levelRenderer.invalidateCompiledGeometry(
                    client.level,
                    client.options,
                    client.gameRenderer.mainCamera(),
                    client.getBlockColors()
            );
        }
    }
}
