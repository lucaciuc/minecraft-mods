package com.lucaciuc.instantfarms;

import com.lucaciuc.instantfarms.network.CraftFarmPayload;
import com.lucaciuc.instantfarms.network.OpenFarmCrafterPayload;
import com.lucaciuc.instantfarms.network.PlaceFarmPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/** Main entrypoint for Instant Farms 1.0.0 by lucaciuc. */
public final class InstantFarmsMod implements ModInitializer {
    public static final String MOD_ID = "instantfarms";

    @Override
    public void onInitialize() {
        InstantFarmsBlocks.initialize();

        PayloadTypeRegistry.clientboundPlay().register(OpenFarmCrafterPayload.TYPE, OpenFarmCrafterPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CraftFarmPayload.TYPE, CraftFarmPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PlaceFarmPayload.TYPE, PlaceFarmPayload.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(CraftFarmPayload.TYPE, (payload, ctx) -> {
            ServerPlayer player = ctx.player();
            ctx.server().execute(() -> FarmBuilderService.handleCraft(player, payload.farmId()));
        });

        ServerPlayNetworking.registerGlobalReceiver(PlaceFarmPayload.TYPE, (payload, ctx) -> {
            ServerPlayer player = ctx.player();
            ctx.server().execute(() -> FarmBuilderService.handlePlace(player, payload.farmId(), payload.origin(), payload.frontFacing()));
        });

        ServerLifecycleEvents.SERVER_STARTED.register(FarmChunkManager::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(FarmChunkManager::onServerStopping);
        ServerTickEvents.END_LEVEL_TICK.register(FarmChunkManager::onLevelTick);
        PlayerBlockBreakEvents.BEFORE.register(FarmChunkManager::onBlockBreak);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                FarmBuilderService.clearPlayer(handler.player.getUUID()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("instantfarms")
                        .then(Commands.literal("undo")
                                .executes(ctx -> {
                                    if (ctx.getSource().getEntity() instanceof ServerPlayer sp) {
                                        return FarmBuilderService.undoLast(sp);
                                    }
                                    return 0;
                                }))
                        .then(Commands.literal("chunks")
                                .executes(ctx -> {
                                    if (ctx.getSource().getEntity() instanceof ServerPlayer sp) {
                                        return FarmChunkManager.listChunks(sp);
                                    }
                                    return 0;
                                }))
                        .then(Commands.literal("clear_chunks")
                                .executes(ctx -> {
                                    if (ctx.getSource().getEntity() instanceof ServerPlayer sp) {
                                        return FarmChunkManager.clearAllChunks(sp);
                                    }
                                    return 0;
                                }))));
    }
}
