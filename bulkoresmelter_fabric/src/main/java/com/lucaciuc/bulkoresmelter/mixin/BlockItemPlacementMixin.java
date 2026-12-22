package com.lucaciuc.bulkoresmelter.mixin;

import com.lucaciuc.bulkoresmelter.BulkOreSmelterMod;
import com.lucaciuc.bulkoresmelter.network.StartFurnaceArrayPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Automatically detects when a non-sneaking player places a Furnace or Blast Furnace while carrying
 * additional Furnaces/Blast Furnaces in their inventory, offering the interactive 3D wireframe array placer.
 */
@Mixin(BlockItem.class)
public abstract class BlockItemPlacementMixin {
    @Inject(method = "place", at = @At("RETURN"))
    private void bulkoresmelter$onPlaceFurnace(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (cir.getReturnValue() == null || !cir.getReturnValue().consumesAction()) {
            return;
        }
        Level level = context.getLevel();
        if (level.isClientSide()) {
            return;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        // Sneaking opts out cleanly when the player wants to place a single furnace without the array placer
        if (player.isShiftKeyDown()) {
            return;
        }
        BlockPos pos = context.getClickedPos();
        BlockState placed = level.getBlockState(pos);
        boolean isBlast = placed.is(Blocks.BLAST_FURNACE);
        boolean isRegular = placed.is(Blocks.FURNACE);
        if (!isBlast && !isRegular) {
            return;
        }

        // Trigger whenever the player still carries at least 1 additional Furnace or Blast Furnace (or in Creative)
        if (!player.isCreative()) {
            Inventory inv = player.getInventory();
            int remaining = BulkOreSmelterMod.countInventoryItem(inv, Items.FURNACE)
                    + BulkOreSmelterMod.countInventoryItem(inv, Items.BLAST_FURNACE);
            if (remaining <= 0) {
                return;
            }
        }

        Direction facing = placed.hasProperty(AbstractFurnaceBlock.FACING)
                ? placed.getValue(AbstractFurnaceBlock.FACING)
                : player.getDirection().getOpposite();
        if (!facing.getAxis().isHorizontal()) {
            facing = player.getDirection().getOpposite();
        }
        if (ServerPlayNetworking.canSend(player, StartFurnaceArrayPayload.TYPE)) {
            ServerPlayNetworking.send(player, new StartFurnaceArrayPayload(pos, facing, isBlast));
        }
    }
}
