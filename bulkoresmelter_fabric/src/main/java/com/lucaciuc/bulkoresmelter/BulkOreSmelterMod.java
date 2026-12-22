package com.lucaciuc.bulkoresmelter;

import com.lucaciuc.bulkoresmelter.network.PlaceFurnaceArrayPayload;
import com.lucaciuc.bulkoresmelter.network.StartFurnaceArrayPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Bulk Ore Smelter 1.1.0 main entrypoint by lucaciuc.
 * Registers S2C/C2S networking for the Interactive 3D Wireframe Furnace Array Auto-Placer.
 */
public final class BulkOreSmelterMod implements ModInitializer {
    private static final double MAX_ANCHOR_REACH_SQR = 26.0 * 26.0;
    private static final int MAX_OFFSET_FROM_ANCHOR = 20;

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(StartFurnaceArrayPayload.TYPE, StartFurnaceArrayPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PlaceFurnaceArrayPayload.TYPE, PlaceFurnaceArrayPayload.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(PlaceFurnaceArrayPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handlePlaceArray(player, payload));
        });
    }

    public static int countInventoryItem(Inventory inv, Item target) {
        int count = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(target)) {
                count += st.getCount();
            }
        }
        return count;
    }

    private static boolean consumeOneItem(Inventory inv, Item target) {
        // Consume from main hand first, then offhand, then rest of inventory for natural UX
        int selected = inv.getSelectedSlot();
        if (selected >= 0 && selected < 9) {
            ItemStack held = inv.getItem(selected);
            if (!held.isEmpty() && held.is(target)) {
                held.shrink(1);
                if (held.isEmpty()) inv.setItem(selected, ItemStack.EMPTY);
                return true;
            }
        }
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(target)) {
                st.shrink(1);
                if (st.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                return true;
            }
        }
        return false;
    }

    private static void handlePlaceArray(ServerPlayer player, PlaceFurnaceArrayPayload payload) {
        if (player == null || !player.isAlive() || player.hasDisconnected() || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.level();
        BlockPos anchor = payload.anchorPos();
        if (anchor == null || !level.isLoaded(anchor)) {
            return;
        }
        if (player.distanceToSqr(anchor.getX() + 0.5, anchor.getY() + 0.5, anchor.getZ() + 0.5) > MAX_ANCHOR_REACH_SQR) {
            return;
        }
        Direction facing = payload.facing();
        if (facing == null || !facing.getAxis().isHorizontal()) {
            facing = player.getDirection().getOpposite();
        }

        // Verify anchor still holds a Furnace or Blast Furnace
        BlockState anchorState = level.getBlockState(anchor);
        if (!anchorState.is(Blocks.FURNACE) && !anchorState.is(Blocks.BLAST_FURNACE)) {
            return;
        }

        long[] positions = payload.positions();
        if (positions == null || positions.length == 0) {
            return;
        }

        boolean isCreative = player.isCreative();
        Inventory inv = player.getInventory();
        Item primaryItem = payload.anchorIsBlast() ? Items.BLAST_FURNACE : Items.FURNACE;
        Item secondaryItem = payload.anchorIsBlast() ? Items.FURNACE : Items.BLAST_FURNACE;
        Block primaryBlock = payload.anchorIsBlast() ? Blocks.BLAST_FURNACE : Blocks.FURNACE;
        Block secondaryBlock = payload.anchorIsBlast() ? Blocks.FURNACE : Blocks.BLAST_FURNACE;

        int placedBlast = 0;
        int placedRegular = 0;
        int limit = Math.min(positions.length, PlaceFurnaceArrayPayload.MAX_POSITIONS);
        int minY = level.getMinY();
        int maxY = level.getMaxY();

        for (int i = 0; i < limit; i++) {
            BlockPos pos = BlockPos.of(positions[i]);
            if (pos.equals(anchor)) continue;
            if (pos.getY() < minY || pos.getY() >= maxY) continue;
            if (Math.abs(pos.getX() - anchor.getX()) > MAX_OFFSET_FROM_ANCHOR
                    || Math.abs(pos.getY() - anchor.getY()) > MAX_OFFSET_FROM_ANCHOR
                    || Math.abs(pos.getZ() - anchor.getZ()) > MAX_OFFSET_FROM_ANCHOR) {
                continue;
            }
            if (!level.isLoaded(pos)) continue;

            BlockState existing = level.getBlockState(pos);
            if (!existing.canBeReplaced()) continue;

            Block chosenBlock;
            if (isCreative) {
                chosenBlock = primaryBlock;
            } else if (consumeOneItem(inv, primaryItem)) {
                chosenBlock = primaryBlock;
            } else if (consumeOneItem(inv, secondaryItem)) {
                chosenBlock = secondaryBlock;
            } else {
                break;
            }

            BlockState targetState = chosenBlock.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, facing);
            if (!level.isUnobstructed(targetState, pos, CollisionContext.empty())) {
                // Refund consumed item if entity stepped into block at last millisecond
                if (!isCreative) {
                    inv.add(new ItemStack(chosenBlock.asItem(), 1));
                }
                continue;
            }

            if (level.setBlock(pos, targetState, 3)) {
                if (chosenBlock == Blocks.BLAST_FURNACE) {
                    placedBlast++;
                } else {
                    placedRegular++;
                }
            } else if (!isCreative) {
                inv.add(new ItemStack(chosenBlock.asItem(), 1));
            }
        }

        int totalPlaced = placedBlast + placedRegular;
        if (totalPlaced > 0) {
            if (!isCreative) {
                inv.setChanged();
                player.inventoryMenu.broadcastChanges();
            }
            Blocks.FURNACE.defaultBlockState().getSounds(level).placeSound()
                    .ifPresent(s -> level.playSound(null, anchor, s.value(), SoundSource.BLOCKS, 1.0F, 1.05F));
            String modeLabel = payload.floorMode() ? "Floor" : "Wall";
            StringBuilder msg = new StringBuilder();
            msg.append("Auto-placed ").append(totalPlaced).append(" furnace").append(totalPlaced == 1 ? "" : "s")
                    .append(" (").append(Math.max(1, payload.width())).append("×").append(Math.max(1, payload.height()))
                    .append(" ").append(modeLabel);
            if (placedBlast > 0 && placedRegular > 0) {
                msg.append(": ").append(placedBlast).append(" Blast, ").append(placedRegular).append(" Regular");
            }
            msg.append(")");
            player.sendOverlayMessage(Component.literal(msg.toString()).withStyle(ChatFormatting.GREEN));
        }
    }
}
