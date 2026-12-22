package com.tradepredictor.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.tradepredictor.client.gui.TradePredictorScreen;
import com.tradepredictor.config.TradePredictorConfig;
import com.tradepredictor.network.TradePredictionPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class TradePredictorClient implements ClientModInitializer {

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("tradepredictor", "general"));

    @Override
    public void onInitializeClient() {
        TradePredictorConfig.get();

        KeyMapping configKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.tradepredictor.config",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_K,
                CATEGORY
        ));

        KeyMapping toggleHudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.tradepredictor.toggle_hud",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));

        ClientPlayNetworking.registerGlobalReceiver(TradePredictionPayload.TYPE, (payload, context) ->
                context.client().execute(() -> TradePredictorClientState.onServerPayload(payload)));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                client.execute(TradePredictorClientState::pushRequestToServerOrFallback));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
                client.execute(TradePredictorClientState::resetOnDisconnect));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (configKey.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.setScreenAndShow(new TradePredictorScreen(null));
                }
            }
            while (toggleHudKey.consumeClick()) {
                if (client.gui.screen() != null) continue;
                TradePredictorConfig cfg = TradePredictorConfig.get();
                cfg.hudVisibility = cfg.hudVisibility.next();
                cfg.save();
                if (client.player != null) {
                    client.player.sendOverlayMessage(Component.literal(
                            "\u00A7eTrade Predictor HUD: \u00A7b" + cfg.hudVisibility.displayName));
                }
            }
        });
    }
}
