package com.lucaciuc.instantfarms;

import com.lucaciuc.instantfarms.network.CraftFarmPayload;
import com.lucaciuc.instantfarms.network.OpenFarmCrafterPayload;
import com.lucaciuc.instantfarms.network.PlaceFarmPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.function.BiPredicate;

/** Main entrypoint for Instant Farms by lucaciuc. */
public final class InstantFarmsMod implements ModInitializer {
    public static final String MOD_ID = "instantfarms";

    @Override
    public void onInitialize() {
        FarmConfig.load();
        ReplantBehavior.register();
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
        AttackBlockCallback.EVENT.register(FarmChunkManager::onHit);
        FabricLoader.getInstance().getObjectShare().put("instantfarms:is_farm_block",
                (BiPredicate<Level, BlockPos>) FarmChunkManager::isFarmBlock);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            FarmBuilderService.clearPlayer(handler.player.getUUID());
            FarmChunkManager.clearPlayer(handler.player.getUUID());
        });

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
                                        return FarmChunkManager.setLoading(sp, false);
                                    }
                                    return 0;
                                }))
                        .then(Commands.literal("load_chunks")
                                .executes(ctx -> {
                                    if (ctx.getSource().getEntity() instanceof ServerPlayer sp) {
                                        return FarmChunkManager.setLoading(sp, true);
                                    }
                                    return 0;
                                }))));
    }
}
