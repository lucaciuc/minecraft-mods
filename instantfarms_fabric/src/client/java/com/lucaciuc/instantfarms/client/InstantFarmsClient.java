package com.lucaciuc.instantfarms.client;

import com.lucaciuc.instantfarms.network.OpenFarmCrafterPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/** Client entrypoint for Instant Farms 1.0.0 by lucaciuc (zero mixins). */
public final class InstantFarmsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        FarmPlacementPreviewClient.initialize();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("instantfarms", "general")
        );
        KeyMapping rotateKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.instantfarms.rotate",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_R,
                category
        ));

        ClientPlayNetworking.registerGlobalReceiver(OpenFarmCrafterPayload.TYPE, (payload, ctx) ->
                ctx.client().execute(() -> ctx.client().setScreenAndShow(new FarmCrafterScreen())));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> FarmPlacementPreviewClient.clear());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> FarmPlacementPreviewClient.clear());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (rotateKey.consumeClick()) {
                if (client.gui.screen() == null && FarmPlacementPreviewClient.hasActivePreview()) {
                    FarmPlacementPreviewClient.rotate();
                }
            }
            FarmPlacementPreviewClient.tick(client);
        });
    }
}
