package com.lucaciuc.pocketshulker;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class PocketShulkerMod implements ModInitializer {
    @Override
    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(
                PocketShulkerPayloads.OpenPocketShulkerPayload.TYPE,
                PocketShulkerPayloads.OpenPocketShulkerPayload.STREAM_CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                PocketShulkerPayloads.ToggleAutoRefillPayload.TYPE,
                PocketShulkerPayloads.ToggleAutoRefillPayload.STREAM_CODEC
        );

        ServerPlayNetworking.registerGlobalReceiver(
                PocketShulkerPayloads.OpenPocketShulkerPayload.TYPE,
                (payload, context) -> context.server().execute(() ->
                        PocketShulkerHelper.openShulkerFromSlot(context.player(), payload.inventorySlot())
                )
        );

        ServerPlayNetworking.registerGlobalReceiver(
                PocketShulkerPayloads.ToggleAutoRefillPayload.TYPE,
                (payload, context) -> context.server().execute(() ->
                        PocketShulkerAutoRefill.toggle(context.player())
                )
        );

        // Shift + Right-click in air while holding a Shulker Box opens it directly.
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack held = player.getItemInHand(hand);
            if (!player.isShiftKeyDown() || !PocketShulkerHelper.isShulkerBox(held)) {
                return InteractionResult.PASS;
            }
            if (!world.isClientSide() && player instanceof ServerPlayer serverPlayer) {
                int slot = (hand == InteractionHand.MAIN_HAND)
                        ? serverPlayer.getInventory().getSelectedSlot()
                        : Inventory.SLOT_OFFHAND;
                PocketShulkerHelper.openShulkerFromSlot(serverPlayer, slot);
            }
            return InteractionResult.SUCCESS;
        });

        ServerTickEvents.END_SERVER_TICK.register(PocketShulkerAutoRefill::tickServer);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                PocketShulkerAutoRefill.onPlayerDisconnect(handler.player.getUUID())
        );

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("pocketshulker")
                        .then(Commands.literal("autorefill").executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            PocketShulkerAutoRefill.toggle(player);
                            return 1;
                        })))
        );
    }
}
