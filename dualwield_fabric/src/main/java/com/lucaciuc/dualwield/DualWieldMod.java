package com.lucaciuc.dualwield;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DualWieldMod implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("dualwield");

    @Override
    public void onInitialize() {
        DualConfig.load();
        PayloadTypeRegistry.serverboundPlay().register(OffHandAttackPayload.TYPE, OffHandAttackPayload.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(OffHandAttackPayload.TYPE, (payload, context) ->
                context.server().execute(() -> DualMelee.handleOffHandAttack(context.player(), payload.entityId())));
    }
}
