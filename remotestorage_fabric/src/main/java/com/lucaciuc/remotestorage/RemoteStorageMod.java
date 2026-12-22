package com.lucaciuc.remotestorage;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

public final class RemoteStorageMod implements ModInitializer {
    @Override
    public void onInitialize() {
        // Use registerLarge (2 MB cap) so bases with hundreds of chests & shulkers sync seamlessly.
        PayloadTypeRegistry.clientboundPlay().registerLarge(
                RemoteStoragePayloads.SyncStoragePayload.TYPE,
                RemoteStoragePayloads.SyncStoragePayload.STREAM_CODEC,
                2 * 1024 * 1024
        );
        PayloadTypeRegistry.serverboundPlay().register(
                RemoteStoragePayloads.RequestSyncPayload.TYPE,
                RemoteStoragePayloads.RequestSyncPayload.STREAM_CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                RemoteStoragePayloads.TakeItemPayload.TYPE,
                RemoteStoragePayloads.TakeItemPayload.STREAM_CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                RemoteStoragePayloads.DepositItemPayload.TYPE,
                RemoteStoragePayloads.DepositItemPayload.STREAM_CODEC
        );

        ServerPlayNetworking.registerGlobalReceiver(
                RemoteStoragePayloads.RequestSyncPayload.TYPE,
                (payload, context) -> context.server().execute(() -> {
                    ServerPlayer player = context.player();
                    String msg = "";
                    if (payload.scanNearby()) {
                        int found = RemoteStorageService.scanNearby(player, 32);
                        msg = "Scanned 32m: indexed " + found + " storage blocks.";
                    }
                    RemoteStorageService.sendSync(player, msg);
                })
        );

        ServerPlayNetworking.registerGlobalReceiver(
                RemoteStoragePayloads.TakeItemPayload.TYPE,
                (payload, context) -> context.server().execute(() ->
                        RemoteStorageService.handleTake(context.player(), payload)
                )
        );

        ServerPlayNetworking.registerGlobalReceiver(
                RemoteStoragePayloads.DepositItemPayload.TYPE,
                (payload, context) -> context.server().execute(() ->
                        RemoteStorageService.handleDeposit(context.player(), payload)
                )
        );

        // Index containers whenever a player right-clicks/opens them.
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (!world.isClientSide() && world instanceof ServerLevel serverLevel) {
                if (RemoteStorageService.isTrackableBlock(serverLevel.getBlockState(hitResult.getBlockPos()))) {
                    RemoteStorageService.indexLoadedContainer(serverLevel, hitResult.getBlockPos());
                }
            }
            return InteractionResult.PASS;
        });

        // Remove broken containers (and handle double-chest splits cleanly).
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (!world.isClientSide() && world instanceof ServerLevel serverLevel) {
                if (RemoteStorageService.isTrackableBlock(state)) {
                    RemoteStorageService.handleContainerBroken(serverLevel, pos);
                }
            }
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("remotestorage")
                        .then(Commands.literal("scan")
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    int n = RemoteStorageService.scanNearby(player, 32);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Remote Storage: indexed " + n + " containers within 32 blocks."), false);
                                    return 1;
                                })
                                .then(Commands.argument("radius", IntegerArgument.integer(4, 64))
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            int r = IntegerArgument.getInteger(ctx, "radius");
                                            int n = RemoteStorageService.scanNearby(player, r);
                                            ctx.getSource().sendSuccess(() -> Component.literal("Remote Storage: indexed " + n + " containers within " + r + " blocks."), false);
                                            return 1;
                                        }))))
        );
    }
}
