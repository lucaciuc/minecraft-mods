package com.lucaciuc.superbeacons.client;

import com.lucaciuc.superbeacons.SuperBeaconsPayloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class SuperBeaconsClientMod implements ClientModInitializer {
    public static int syncedLevels = 0;
    public static int syncedRange = 0;
    public static int syncedMaxLevel = 1;
    public static int syncedActiveMask = 0;
    public static int syncedChosenLevel = 1;
    public static long syncedEffectOverrides = 0L;
    public static long syncVersion = 0L;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(
                SuperBeaconsPayloads.SyncSuperBeaconPayload.TYPE,
                (payload, context) -> context.client().execute(() -> {
                    syncedLevels = payload.levels();
                    syncedRange = payload.range();
                    syncedMaxLevel = Math.max(1, payload.maxLevel());
                    syncedActiveMask = payload.activeMask();
                    syncedChosenLevel = Math.clamp(payload.chosenLevel(), 1, syncedMaxLevel);
                    syncedEffectOverrides = payload.effectOverrides();
                    syncVersion++;
                })
        );
    }
}
