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
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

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

    private record UndoRecord(ResourceKey<Level> dimension, String farmId, BlockPos origin, List<SavedBlock> blocks) {
    }

    private static final Map<UUID, UndoRecord> UNDO_MAP = new HashMap<>();

    private FarmBuilderService() {
    }

    public static void clearPlayer(UUID uuid) {
        UNDO_MAP.remove(uuid);
    }

    /** Named, enchanted, damaged or otherwise changed items are never used as material. */
    private static boolean isPlain(ItemStack stack, Item target) {
        return !stack.isEmpty() && stack.is(target) && stack.getComponentsPatch().isEmpty();
    }

    public static int countItem(Inventory inv, Item target) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (isPlain(st, target)) {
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
            if (isPlain(st, target)) {
                int take = Math.min(rem, st.getCount());
                st.shrink(take);
                if (st.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                rem -= take;
            }
        }
    }

    /** Takes one kit, the one in hand first, and returns it, or null if there is none. */
    private static ItemStack takeKit(Inventory inv, Item kitItem) {
        int sel = inv.getSelectedSlot();
        int slot = sel >= 0 && sel < 9 && inv.getItem(sel).is(kitItem) ? sel : -1;
        for (int i = 0; i < inv.getContainerSize() && slot < 0; i++) {
            if (inv.getItem(i).is(kitItem)) slot = i;
        }
        if (slot < 0) return null;
        ItemStack kit = inv.getItem(slot).split(1);
        if (inv.getItem(slot).isEmpty()) inv.setItem(slot, ItemStack.EMPTY);
        return kit;
    }

    private static boolean nearFarmCrafter(ServerPlayer player) {
        BlockPos at = player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-8, -5, -8), at.offset(8, 6, 8))) {
            if (player.level().isLoaded(pos) && player.level().getBlockState(pos).is(InstantFarmsBlocks.FARM_CRAFTER_BLOCK)) return true;
        }
        return false;
    }

    public static void handleCraft(ServerPlayer player, String farmId) {
        if (player == null || !player.isAlive() || player.hasDisconnected() || player.isSpectator()) return;
        if (!nearFarmCrafter(player)) {
            player.sendOverlayMessage(Component.literal("Stand next to a Farm Crafter.").withStyle(ChatFormatting.RED));
            return;
        }
        FarmBlueprint bp = FarmRegistry.get(farmId);
        Item kitItem = InstantFarmsBlocks.getKitItem(farmId);
        if (bp == null || kitItem == null) return;

        Inventory inv = player.getInventory();
        boolean creative = player.isCreative();
        if (!creative) {
            if (!hasAllMaterials(inv, bp.cost())) {
                player.sendOverlayMessage(Component.literal("Missing materials for " + bp.displayName + "!").withStyle(ChatFormatting.RED));
                return;
            }
            for (Map.Entry<Item, Integer> e : bp.cost().entrySet()) {
                consumeItem(inv, e.getKey(), e.getValue());
                if (e.getKey() == Items.WATER_BUCKET || e.getKey() == Items.LAVA_BUCKET) {
                    FarmChunkManager.giveOrDrop(player, new ItemStack(Items.BUCKET, e.getValue()));
                }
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
        if (player == null || !player.isAlive() || player.hasDisconnected() || player.isSpectator() || !player.mayBuild()) return;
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

        for (int x = 0; x <= rW; x += rW) {
            for (int z = 0; z <= rD; z += rD) {
                BlockPos corner = origin.offset(Math.min(x, rW - 1), 0, Math.min(z, rD - 1));
                if (!level.mayInteract(player, corner)) {
                    player.sendOverlayMessage(Component.literal("You can't build here.").withStyle(ChatFormatting.RED));
                    return;
                }
            }
        }

        int minY = level.getMinY();
        int maxY = level.getMaxY();
        List<SavedBlock> undoBlocks = new ArrayList<>(bp.blocks.size());

        // Every block of the farm and every spot that has to stay empty must be free (plants are cleared)
        List<BlockPos> targets = new ArrayList<>(bp.blocks.size() + bp.air.size());
        for (FarmBlueprint.BlockEntry e : bp.blocks) targets.add(bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing));
        for (BlockPos a : bp.air) targets.add(bp.transformPos(origin, a.getX(), a.getY(), a.getZ(), frontFacing));
        for (BlockPos pos : targets) {
            if (pos.getY() < minY || pos.getY() > maxY || !level.isLoaded(pos)) {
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
        ItemStack kit = creative ? player.getMainHandItem() : takeKit(player.getInventory(), kitItem);
        if (kit == null) {
            player.sendOverlayMessage(Component.literal("You need the " + bp.displayName + " Kit!").withStyle(ChatFormatting.RED));
            return;
        }
        Map<String, Integer> missing = KitContents.missing(kit);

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

        // Rails: exact shape, without letting them adjust themselves to their neighbours
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            if (e.pass() != FarmBlueprint.PASS_EXACT) continue;
            BlockPos pos = bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing);
            level.setBlock(pos, FarmBlueprint.rotateState(e.state(), frontFacing),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE);
        }

        // Dust, walls and fences get their real connections. Dust saved as a dot is meant to stay a dot.
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            boolean dust = e.state().is(Blocks.REDSTONE_WIRE) && (e.state().getValue(BlockStateProperties.NORTH_REDSTONE).isConnected()
                    || e.state().getValue(BlockStateProperties.EAST_REDSTONE).isConnected());
            if (!dust && !(e.state().getBlock() instanceof CrossCollisionBlock) && !(e.state().getBlock() instanceof WallBlock)) continue;
            BlockPos pos = bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing);
            BlockState now = level.getBlockState(pos);
            if (now.is(e.state().getBlock())) {
                level.setBlock(pos, Block.updateFromNeighbourShapes(now, level, pos), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
        for (FarmBlueprint.BlockEntry e : bp.blocks) {
            BlockPos pos = bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing);
            // A clock driven by a torch only starts once its neighbours are told that the torch is there.
            if (e.state().is(Blocks.REDSTONE_TORCH)) level.updateNeighborsAt(pos, Blocks.REDSTONE_TORCH);
            if (level.getBlockEntity(pos) instanceof CrafterBlockEntity crafter) {
                for (int slot = 1; slot < 9; slot++) crafter.setSlotState(slot, false);
            }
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

        // Starter items. What was taken out before the kit was packed up is missing, unless the player has a replacement.
        for (FarmBlueprint.ContainerFill fill : bp.fills) {
            BlockPos pos = bp.transformPos(origin, fill.x(), fill.y(), fill.z(), frontFacing);
            if (!(level.getBlockEntity(pos) instanceof Container container)) continue;
            int gone = KitContents.take(missing, KitContents.key(fill.item()), fill.count());
            int replaced = creative ? gone : Math.min(gone, countItem(player.getInventory(), fill.item()));
            if (!creative) consumeItem(player.getInventory(), fill.item(), replaced);
            int count = fill.count() - gone + replaced;
            if (count <= 0) continue;
            if (fill.slot() >= 0) {
                container.setItem(fill.slot(), new ItemStack(fill.item(), count));
                container.setChanged();
            } else {
                insertIntoContainer(container, new ItemStack(fill.item(), count));
            }
        }
        if (bp.replantItem != null) {
            for (FarmBlueprint.BlockEntry e : bp.blocks) {
                if (!e.state().is(Blocks.DISPENSER)) continue;
                if (level.getBlockEntity(bp.transformPos(origin, e.x(), e.y(), e.z(), frontFacing)) instanceof Container dispenser) {
                    dispenser.setItem(0, ReplantBehavior.marker(bp.replantItem));
                }
            }
        }

        // Starter mobs and minecarts. The list keeps one entry per planned mob, empty for a missing one.
        List<String> spawnedIds = new ArrayList<>(bp.entities.size());
        for (FarmBlueprint.EntitySpawn es : bp.entities) {
            if (KitContents.take(missing, KitContents.key(es.type()), 1) > 0) {
                boolean cart = es.type() == EntityTypes.HOPPER_MINECART;
                if (cart && !creative && countItem(player.getInventory(), Items.HOPPER_MINECART) > 0) {
                    consumeItem(player.getInventory(), Items.HOPPER_MINECART, 1);
                } else if (!creative) {
                    spawnedIds.add("");
                    continue;
                }
            }
            double[] ep = bp.transformEntityPos(origin, es.x(), es.y(), es.z(), frontFacing);
            Entity entity = es.type().create(level, EntitySpawnReason.COMMAND);
            if (entity == null) {
                spawnedIds.add("");
                continue;
            }
            entity.setPos(ep[0], ep[1], ep[2]);
            if (es.customName() != null && !es.customName().isEmpty()) {
                entity.setCustomName(Component.literal(es.customName()));
                entity.setCustomNameVisible(false);
            }
            if (entity instanceof Mob mob) {
                mob.setBaby(false);
                if (es.persistent()) mob.setPersistenceRequired();
            }
            if (es.setup() != null) es.setup().apply(level, entity);
            if (entity instanceof TamableAnimal tamable) {
                tamable.setTame(true, false);
                tamable.setOrderedToSit(true);
                tamable.setInSittingPose(true);
            }
            level.addFreshEntity(entity);
            spawnedIds.add(entity.getUUID().toString());
        }

        FarmChunkManager.registerFarm(level, bp, origin, frontFacing, spawnedIds, player.getUUID());
        UNDO_MAP.put(player.getUUID(), new UndoRecord(level.dimension(), farmId, origin, undoBlocks));
        if (!creative) {
            player.getInventory().setChanged();
            player.inventoryMenu.broadcastChanges();
        }
        level.playSound(null, origin, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7F, 1.25F);
        level.sendParticles(ParticleTypes.CLOUD, cx, origin.getY() + 1.5, cz, 24, rW * 0.35, 0.8, rD * 0.35, 0.04);
        player.sendOverlayMessage(Component.literal("Built " + bp.displayName + "! It keeps running while you are away (/instantfarms undo to revert)").withStyle(ChatFormatting.GREEN));
        warnAbout(player, level, bp, origin, frontFacing);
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

    private static void warn(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal("[Instant Farms] " + text).withStyle(ChatFormatting.YELLOW));
    }

    /** Tells the player about things around a new farm that would stop it. */
    private static void warnAbout(ServerPlayer player, ServerLevel level, FarmBlueprint bp, BlockPos origin, Direction facing) {
        int pause = FarmConfig.pauseSeconds(level.getServer());
        if (pause > 0) {
            warn(player, "This server pauses after " + pause + " seconds without players, and farms pause with it. "
                    + "Set pause-when-empty-seconds=-1 in server.properties to keep them running.");
        }
        boolean needsMonsters = bp.spawns != null || bp.golemGround >= 0;
        if (needsMonsters && level.getDifficulty() == Difficulty.PEACEFUL) warn(player, "This farm does not work on Peaceful difficulty.");
        if (bp.golemGround < 0) return;
        if (FarmChunkManager.hasSameFarmWithin(level, bp.id, origin, 32)) {
            warn(player, "Another iron farm is within 32 blocks. They can stop each other.");
        }
        int rW = bp.rotatedSizeX(facing);
        int rD = bp.rotatedSizeZ(facing);
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-8, bp.golemGround, -8), origin.offset(rW + 7, bp.sizeY - 1, rD + 7))) {
            boolean inside = pos.getX() >= origin.getX() && pos.getX() < origin.getX() + rW && pos.getZ() >= origin.getZ() && pos.getZ() < origin.getZ() + rD;
            if (inside || !level.isLoaded(pos)) continue;
            BlockState s = level.getBlockState(pos);
            if (s.isFaceSturdy(level, pos, Direction.UP) && level.getBlockState(pos.above()).isAir()) {
                warn(player, "Golems could appear outside the farm, for example on the block at (" + pos.getX() + "," + pos.getY() + ","
                        + pos.getZ() + "), and then the farm stops. Keep 8 blocks around its top part free.");
                return;
            }
        }
    }

    /** Packs the last placed farm up again and puts the old ground back. */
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
        if (!level.isLoaded(rec.origin)) {
            player.sendSystemMessage(Component.literal("Go back to that farm to undo it.").withStyle(ChatFormatting.RED));
            UNDO_MAP.put(player.getUUID(), rec);
            return 0;
        }
        if (!FarmChunkManager.packUp(level, player, rec.farmId, rec.origin)) {
            player.sendSystemMessage(Component.literal("That farm is already gone, nothing to undo.").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        // Reverse order, so that plants come back after the ground below them is handled. Never replaces a block.
        for (int i = rec.blocks.size() - 1; i >= 0; i--) {
            SavedBlock sb = rec.blocks.get(i);
            if (!sb.prevState.isAir() && level.isLoaded(sb.pos) && level.getBlockState(sb.pos).isAir()) {
                level.setBlock(sb.pos, sb.prevState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
        FarmBlueprint bp = FarmRegistry.get(rec.farmId);
        player.sendSystemMessage(Component.literal("Undid " + (bp != null ? bp.displayName : rec.farmId) + " and restored terrain.").withStyle(ChatFormatting.GREEN));
        return 1;
    }
}
