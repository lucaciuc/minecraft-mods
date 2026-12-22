package com.lucaciuc.itemfinder;

import com.lucaciuc.itemfinder.client.gui.ItemFinderConfigScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Pure client-side entrypoint for Item Finder by lucaciuc.
 * Zero mixins, zero server requirement.
 */
public final class ItemFinderClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ItemFinderConfig.load();
        ItemWireframeRenderer.initialize();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("itemfinder", "general")
        );

        KeyMapping toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.itemfinder.toggle",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_I,
                category
        ));

        KeyMapping settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.itemfinder.settings",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                category
        ));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ItemWireframeRenderer.clearTracked());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ItemWireframeRenderer.clearTracked());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (settingsKey.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.setScreenAndShow(new ItemFinderConfigScreen());
                }
            }

            while (toggleKey.consumeClick()) {
                if (client.gui.screen() != null) continue;
                boolean altDown = InputConstants.isKeyDown(InputConstants.KEY_LALT)
                        || InputConstants.isKeyDown(InputConstants.KEY_RALT);
                if (altDown) {
                    client.setScreenAndShow(new ItemFinderConfigScreen());
                } else {
                    ItemFinderConfig.enabled = !ItemFinderConfig.enabled;
                    ItemFinderConfig.saveAsync();
                    if (!ItemFinderConfig.enabled) {
                        ItemWireframeRenderer.clearTracked();
                    }
                    if (ItemFinderConfig.showToggleMessage && client.player != null) {
                        String msg = ItemFinderConfig.enabled ? "§bItem Finder: §aON" : "§bItem Finder: §cOFF";
                        client.player.sendOverlayMessage(Component.literal(msg));
                    }
                }
            }

            if (client.level != null && ItemFinderConfig.enabled) {
                ItemWireframeRenderer.refreshTrackedItems(client.level);
            }
        });
    }
}
