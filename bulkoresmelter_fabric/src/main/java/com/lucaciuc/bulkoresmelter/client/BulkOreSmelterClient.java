package com.lucaciuc.bulkoresmelter.client;

import com.lucaciuc.bulkoresmelter.network.StartFurnaceArrayPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Bulk Ore Smelter 1.1.0 client entrypoint by lucaciuc.
 */
public final class BulkOreSmelterClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        FurnaceArrayPlacerClient.initialize();

        ClientPlayNetworking.registerGlobalReceiver(StartFurnaceArrayPayload.TYPE, (payload, context) -> {
            context.client().execute(() -> FurnaceArrayPlacerClient.startSession(
                    payload.anchorPos(),
                    payload.facing(),
                    payload.anchorIsBlast()
            ));
        });
    }
}
