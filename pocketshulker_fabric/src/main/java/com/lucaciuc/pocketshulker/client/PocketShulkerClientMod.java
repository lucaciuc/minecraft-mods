package com.lucaciuc.pocketshulker.client;

import com.lucaciuc.pocketshulker.PocketShulkerPayloads;
import com.lucaciuc.pocketshulker.ShulkerTooltipComponent;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class PocketShulkerClientMod implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("pocketshulker", "main"));

    private static KeyMapping toggleAutoRefillKey;

    @Override
    public void onInitializeClient() {
        ClientTooltipComponentCallback.EVENT.register(component -> {
            if (component instanceof ShulkerTooltipComponent shulker) {
                return new ClientShulkerTooltipComponent(shulker.items());
            }
            return null;
        });

        // Default 'Y' key (free — zero conflicts with vanilla or existing mods).
        toggleAutoRefillKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.pocketshulker.toggle_refill",
                InputConstants.KEY_Y,
                CATEGORY
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleAutoRefillKey.consumeClick()) {
                if (client.player != null && ClientPlayNetworking.canSend(PocketShulkerPayloads.ToggleAutoRefillPayload.TYPE)) {
                    ClientPlayNetworking.send(new PocketShulkerPayloads.ToggleAutoRefillPayload());
                }
            }
        });
    }
}
