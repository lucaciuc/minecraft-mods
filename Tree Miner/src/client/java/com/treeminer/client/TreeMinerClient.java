package com.treeminer.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.treeminer.TreeMinerConfig;
import com.treeminer.TreeMiningLogic;
import com.treeminer.client.gui.TreeMinerScreen;
import com.treeminer.network.ConfigPayload;
import com.treeminer.network.TreeActivationPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

public class TreeMinerClient implements ClientModInitializer {
    private static final KeyMapping.Category TREEMINER_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("treeminer", "general"));

    private static KeyMapping activateKey;
    private static boolean lastSentCustomActive = false;

    public static boolean isLocalActivationActive(LocalPlayer player) {
        if (player == null) return false;
        if (activateKey != null && !activateKey.isUnbound() && activateKey.isDown()) {
            return true;
        }
        String mode = TreeMinerConfig.get().activationMode;
        if (TreeMinerConfig.ACTIVATION_ALWAYS.equals(mode)) {
            return true;
        }
        if (TreeMinerConfig.ACTIVATION_SNEAK_DISABLE.equals(mode)) {
            return !player.isShiftKeyDown();
        }
        return player.isShiftKeyDown();
    }

    @Override
    public void onInitializeClient() {
        activateKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.treeminer.activate",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                TREEMINER_CATEGORY
        ));

        TreePreviewRenderer.initialize();

        ClientPlayNetworking.registerGlobalReceiver(ConfigPayload.TYPE, (payload, context) -> {
            context.client().execute(() -> {
                if (!context.client().hasSingleplayerServer()) {
                    TreeMinerConfig.get().applyFromServerJson(payload.json());
                }
                TreePreviewRenderer.invalidate();
            });
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            lastSentCustomActive = false;
            TreePreviewRenderer.invalidate();
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.getConnection() == null) {
                lastSentCustomActive = false;
                return;
            }
            boolean held = client.gui.screen() == null && activateKey != null && !activateKey.isUnbound() && activateKey.isDown();
            if (held != lastSentCustomActive) {
                lastSentCustomActive = held;
                ClientPlayNetworking.send(new TreeActivationPayload(held));
            }
        });

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (!world.isClientSide() || hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            if (player.isShiftKeyDown() && TreeMiningLogic.isValidAxe(player.getMainHandItem())) {
                Minecraft.getInstance().execute(() -> {
                    Minecraft.getInstance().setScreenAndShow(new TreeMinerScreen());
                });
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
    }
}
