package com.lucaciuc.instantfarms;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Authoritative server-side 1:1 crafting, safe collision-checked instant placement,
 * container filling, starter entity spawning, and per-player /instantfarms undo.
 */
public final class FarmBuilderService {
    private static final double MAX_PLACE_DIST_SQR = 28.0 * 28.0;

    private record SavedBlock(BlockPos pos, BlockState prevState) {
    }

    private record UndoRecord(ResourceKey<Level> dimension, String farmId, BlockPos origin, Direction frontFacing, List<SavedBlock> blocks, List<UUID> entities) {
    }

    private static final Map<UUID, UndoRecord> UNDO_MAP = new HashMap<>();

    private FarmBuilderService() {
    }

    public static void clearPlayer(UUID uuid) {
        UNDO_MAP.remove(uuid);
    }

    public static int countItem(Inventory inv, Item target) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(target)) {
                total += st.getCount();
            }
        }
        return total;
    }

    private static boolean hasAllMaterials(Inventory inv, Map<Item, Integer> bom) {
        for (Map.Entry<Item, Integer> e : bom.entrySet()) {
            if (countItem(inv, e.getKey()) < e.getValue()) {
                return false;
            }
        }
        return true;
    }

    private static void consumeItem(Inventory inv, Item target, int amount) {
        int rem = amount;
        for (int i = 0; i < inv.getContainerSize() && rem > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(target)) {
                int take = Math.min(rem, st.getCount());
                st.shrink(take);
                if (st.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                rem -= take;
            }
        }
    }

    private static boolean consumeOneKit(Inventory inv, Item kitItem) {
        int sel = inv.getSelectedSlot();
        if (sel >= 0 && sel < 9) {
            ItemStack held = inv.getItem(sel);
            if (!held.isEmpty() && held.is(kitItem)) {
                held.shrink(1);
                if (held.isEmpty()) inv.setItem(sel, ItemStack.EMPTY);
                return true;
            }
        }
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(kitItem)) {
                st.shrink(1);
                if (st.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                return true;
            }
        }
        return false;
    }

    public static void handleCraft(ServerPlayer player, String farmId) {
        if (player == null || !player.isAlive() || player.hasDisconnected()) return;
        FarmBlueprint bp = FarmRegistry.get(farmId);
        Item kitItem = InstantFarmsBlocks.getKitItem(farmId);
        if (bp == null || kitItem == null) return;

        Inventory inv = player.getInventory();
        boolean creative = player.isCreative();
        if (!creative) {
            if (!hasAllMaterials(inv, bp.bom)) {
                player.sendOverlayMessage(Component.literal("Missing materials for " + bp.displayName + "!").withStyle(ChatFormatting.RED));
                return;
            }
            for (Map.Entry<Item, Integer> e : bp.bom.entrySet()) {
                consumeItem(inv, e.getKey(), e.getValue());
            }
            inv.setChanged();
        }

        ItemStack out = new ItemStack(kitItem, 1);
        if (!inv.add(out)) {
            player.drop(out, false, Prediction.SERVER_ONLY);
        }
        player.inventoryMenu.broadcastChanges();
        player.level().playSound(null, player.blockPosition(), SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.9F, 1.05F);
        player.sendOverlayMessage(Component.literal("Crafted " + bp.displayName + " Kit!").withStyle(ChatFormatting.GREEN));
    }

    public static void handlePlace(ServerPlayer player, String farmId, BlockPos origin, Direction frontFacing) {
        if (player == null || !player.isAlive() || player.hasDisconnected() || player.isSpectator()) return;
        FarmBlueprint bp = FarmRegistry.get(farmId);
        Item kitItem = InstantFarmsBlocks.getKitItem(farmId);
        if (bp == null || kitItem == null || origin == null) return;
        if (frontFacing == null || !frontFacing.getAxis().isHorizontal()) {
            frontFacing = player.getDirection().getOpposite();
        }

        ServerLevel level = player.level();
        int rW = bp.rotatedSizeX(frontFacing);
        int rD = bp.rotatedSizeZ(frontFacing);
        double cx = origin.getX() + rW * 0.5;
        double cy = origin.getY() + 1.0;
        double cz = origin.getZ() + rD * 0.5;
        if (player.distanceToSqr(cx, cy, cz) > MAX_PLACE_DIST_SQR + rW * rW + rD * rD) {
            player.sendOverlayMessage(Component.literal("Too far away to build this farm.").withStyle(ChatFormatting.RED));
            return;
        }

        int minY = level.getMinY();
        int maxY = level.getMaxY();
        List<SavedBlock> undoBlocks = new ArrayList<>(bp.blocks.size());

        // Validate every single target block (safe foliage clear, refuse solid collisions)
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            BlockPos pos = bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing);
            if (pos.getY() < minY || pos.getY() >= maxY || !level.isLoaded(pos)) {
                player.sendOverlayMessage(Component.literal("Farm footprint is outside loaded world bounds!").withStyle(ChatFormatting.RED));
                return;
            }
            BlockState existing = level.getBlockState(pos);
            if (!FarmPlacementRules.isReplaceable(existing)) {
                player.sendOverlayMessage(Component.literal("Blocked by " + existing.getBlock().getName().getString()
                        + " at (" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + ")!").withStyle(ChatFormatting.RED));
                return;
            }
            undoBlocks.add(new SavedBlock(pos, existing));
        }

        boolean creative = player.isCreative();
        if (!creative && !consumeOneKit(player.getInventory(), kitItem)) {
            player.sendOverlayMessage(Component.literal("You need the " + bp.displayName + " Kit!").withStyle(ChatFormatting.RED));
            return;
        }

        // Clear harmless foliage/snow first with zero item drops
        for (SavedBlock sb : undoBlocks) {
            if (!sb.prevState.isAir()) {
                level.setBlock(sb.pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        // Pass 0: structural solid blocks
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            if (e.pass() != 0) continue;
            BlockPos pos = bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing);
            BlockState rotated = FarmBlueprint.rotateState(e.state(), frontFacing);
            level.setBlock(pos, rotated, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }

        // Pass 1: attachments, redstone, fluids, beds, crops, hoppers, dripstone
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            if (e.pass() != 1) continue;
            BlockPos pos = bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing);
            BlockState rotated = FarmBlueprint.rotateState(e.state(), frontFacing);
            level.setBlock(pos, rotated, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }

        // Trigger clean visual/fluid/redstone updates once full structure is seated
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            BlockPos pos = bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing);
            BlockState cur = level.getBlockState(pos);
            level.sendBlockUpdated(pos, cur, cur, Block.UPDATE_ALL);
            if (cur.is(Blocks.WATER) || cur.is(Blocks.LAVA)) {
                level.scheduleTick(pos, cur.getFluidState().getType(), 1);
            }
        }

        // Populate containers (dispensers, chests, barrels, hoppers)
        for (FarmBlueprint.ContainerFill fill : bp.fills) {
            BlockPos pos = bp.transformPos(origin, fill.x(), fill.y(), fill.z(), frontFacing);
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof Container container) {
                insertIntoContainer(container, new ItemStack(fill.item(), fill.count()));
            }
        }

        // Spawn starter entities (Hopper Minecart, Sheep, Bees, Chickens, Cows, Villagers, named Zombie)
        List<UUID> spawnedIds = new ArrayList<>(bp.entities.size());
        for (FarmBlueprint.EntitySpawn es : bp.entities) {
            double[] ep = bp.transformEntityPos(origin, es.x(), es.y(), es.z(), frontFacing);
            Entity entity = es.type().create(level, EntitySpawnReason.COMMAND);
            if (entity == null) continue;
            entity.setPos(ep[0], ep[1], ep[2]);
            if (es.customName() != null && !es.customName().isEmpty()) {
                entity.setCustomName(Component.literal(es.customName()));
                entity.setCustomNameVisible(false);
            }
            if (es.persistent() && entity instanceof Mob mob) {
                mob.setPersistenceRequired();
            }
            if (entity instanceof TamableAnimal tamable) {
                tamable.setTame(true, false);
                tamable.setOrderedToSit(true);
                tamable.setInSittingPose(true);
            }
            level.addFreshEntity(entity);
            spawnedIds.add(entity.getUUID());
        }

        FarmChunkManager.registerFarm(level, bp, origin, frontFacing, spawnedIds);
        UNDO_MAP.put(player.getUUID(), new UndoRecord(level.dimension(), farmId, origin, frontFacing, undoBlocks, spawnedIds));
        if (!creative) {
            player.getInventory().setChanged();
            player.inventoryMenu.broadcastChanges();
        }
        level.playSound(null, origin, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7F, 1.25F);
        level.sendParticles(ParticleTypes.CLOUD, cx, origin.getY() + 1.5, cz, 24, rW * 0.35, 0.8, rD * 0.35, 0.04);
        player.sendOverlayMessage(Component.literal("Built " + bp.displayName + "! (Chunk-loaded 24/7 · /instantfarms undo to revert)").withStyle(ChatFormatting.GREEN));
    }

    private static void insertIntoContainer(Container container, ItemStack stack) {
        for (int i = 0; i < container.getContainerSize() && !stack.isEmpty(); i++) {
            ItemStack cur = container.getItem(i);
            if (cur.isEmpty()) {
                int move = Math.min(stack.getCount(), stack.getMaxStackSize());
                container.setItem(i, stack.split(move));
            } else if (ItemStack.isSameItemSameComponents(cur, stack) && cur.getCount() < cur.getMaxStackSize()) {
                int add = Math.min(stack.getCount(), cur.getMaxStackSize() - cur.getCount());
                cur.grow(add);
                stack.shrink(add);
            }
        }
        container.setChanged();
    }

    public static int undoLast(ServerPlayer player) {
        UndoRecord rec = UNDO_MAP.remove(player.getUUID());
        if (rec == null) {
            player.sendSystemMessage(Component.literal("No recent instant farm placement to undo.").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        ServerLevel level = player.level();
        if (!level.dimension().equals(rec.dimension)) {
            player.sendSystemMessage(Component.literal("Return to the dimension where you placed that farm to undo it.").withStyle(ChatFormatting.RED));
            UNDO_MAP.put(player.getUUID(), rec);
            return 0;
        }

        // Remove spawned entities cleanly
        for (UUID id : rec.entities) {
            Entity e = level.getEntity(id);
            if (e != null) {
                e.discard();
            }
        }

        FarmChunkManager.unregisterFarm(level, rec.farmId, rec.origin);

        // Sweep any flowing water/lava that spread into interior air cells of the farm before restoring terrain
        FarmBlueprint bpSweep = FarmRegistry.get(rec.farmId);
        if (bpSweep != null) {
            int rW = bpSweep.rotatedSizeX(rec.frontFacing);
            int rD = bpSweep.rotatedSizeZ(rec.frontFacing);
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int bx = rec.origin.getX(); bx < rec.origin.getX() + rW; bx++) {
                for (int by = rec.origin.getY(); by < rec.origin.getY() + bpSweep.sizeY; by++) {
                    for (int bz = rec.origin.getZ(); bz < rec.origin.getZ() + rD; bz++) {
                        cursor.set(bx, by, bz);
                        if (!level.isLoaded(cursor)) continue;
                        BlockState bs = level.getBlockState(cursor);
                        if (bs.is(Blocks.WATER) || bs.is(Blocks.LAVA)) {
                            level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                        }
                    }
                }
            }
        }

        // Restore in reverse order so fluids/attachments clear before solid supports
        for (int i = rec.blocks.size() - 1; i >= 0; i--) {
            SavedBlock sb = rec.blocks.get(i);
            if (level.isLoaded(sb.pos)) {
                level.setBlock(sb.pos, sb.prevState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }

        Item kitItem = InstantFarmsBlocks.getKitItem(rec.farmId);
        if (kitItem != null && !player.isCreative()) {
            ItemStack refund = new ItemStack(kitItem, 1);
            if (!player.getInventory().add(refund)) {
                player.drop(refund, false, Prediction.SERVER_ONLY);
            }
            player.getInventory().setChanged();
            player.inventoryMenu.broadcastChanges();
        }
        FarmBlueprint bp = FarmRegistry.get(rec.farmId);
        String name = bp != null ? bp.displayName : rec.farmId;
        level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.9F, 0.8F);
        player.sendSystemMessage(Component.literal("Undid " + name + " and restored terrain.").withStyle(ChatFormatting.GREEN));
        return 1;
    }
}
