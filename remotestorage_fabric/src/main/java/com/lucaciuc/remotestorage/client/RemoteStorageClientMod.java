package com.lucaciuc.remotestorage.client;

import com.lucaciuc.remotestorage.RemoteStoragePayloads;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import java.util.List;

public final class RemoteStorageClientMod implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("remotestorage", "main"));

    public static KeyMapping openTerminalKey;

    public static int lastTotalContainers = 0;
    public static String lastStatusMessage = "";
    public static List<RemoteStoragePayloads.ContainerSummary> lastContainers = List.of();
    public static List<RemoteStoragePayloads.RemoteItemView> lastItems = List.of();
    public static long syncRevision = 0L;

    @Override
    public void onInitializeClient() {
        // Default 'J' key (free — zero conflicts with vanilla or existing mods).
        openTerminalKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.remotestorage.open",
                InputConstants.KEY_J,
                CATEGORY
        ));

        ClientPlayNetworking.registerGlobalReceiver(
                RemoteStoragePayloads.SyncStoragePayload.TYPE,
                (payload, context) -> context.client().execute(() -> {
                    lastTotalContainers = payload.totalContainers();
                    lastStatusMessage = payload.statusMessage();
                    lastContainers = payload.containers();
                    lastItems = payload.items();
                    syncRevision++;
                    if (context.client().gui.screen() instanceof RemoteStorageScreen screen) {
                        screen.onDataSynced();
                    }
                })
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openTerminalKey.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) {
                    if (ClientPlayNetworking.canSend(RemoteStoragePayloads.RequestSyncPayload.TYPE)) {
                        ClientPlayNetworking.send(new RemoteStoragePayloads.RequestSyncPayload(false));
                    }
                    client.gui.setScreen(new RemoteStorageScreen());
                }
            }
        });
    }
}
