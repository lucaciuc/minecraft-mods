package com.veinminer;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Survival-safe 3-deep Undo ring buffer and Mass Right-Click Tool Actions (Hoe till,
 * Axe strip/scrape/unwax, Shovel path flatten) for Vein Miner 2.0.0 by lucaciuc.
 */
public final class VeinUndoAndTools {
    private static final int MAX_UNDO_HISTORY = 3;
    private static final int MAX_MASS_USE_BLOCKS = 64;
    private static final ThreadLocal<Boolean> IS_MASS_USING = ThreadLocal.withInitial(() -> false);

    public static final class UndoRecord {
        final ResourceKey<Level> dimension;
        final List<Long> positions = new ArrayList<>(32);
        final List<BlockState> states = new ArrayList<>(32);
        final List<ItemStack> recordedDrops = new ArrayList<>(8);
        int recordedXp = 0;

        UndoRecord(ResourceKey<Level> dimension) {
            this.dimension = dimension;
        }

        public void recordBlock(long posLong, BlockState state) {
            this.positions.add(posLong);
            this.states.add(state);
        }

        public void recordDrops(List<ItemStack> batchDrops) {
            if (batchDrops == null || batchDrops.isEmpty()) return;
            for (int i = 0; i < batchDrops.size(); i++) {
                ItemStack src = batchDrops.get(i);
                if (src == null || src.isEmpty()) continue;
                ItemStack copy = src.copy();
                mergeIntoList(this.recordedDrops, copy);
            }
        }

        public void addXp(long xp) {
            if (xp > 0L) {
                long sum = (long) this.recordedXp + xp;
                this.recordedXp = (int) Math.min(Integer.MAX_VALUE, sum);
            }
        }
    }

    private static final Map<UUID, ArrayDeque<UndoRecord>> undoHistory = new HashMap<>();

    private VeinUndoAndTools() {
    }

    public static void clearPlayer(UUID uuid) {
        undoHistory.remove(uuid);
    }

    public static void resetRuntimeState() {
        undoHistory.clear();
    }

    public static UndoRecord beginUndoRecord(ServerPlayer player, ServerLevel level) {
        UndoRecord rec = new UndoRecord(level.dimension());
        ArrayDeque<UndoRecord> stack = undoHistory.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>(MAX_UNDO_HISTORY + 1));
        while (stack.size() >= MAX_UNDO_HISTORY) {
            stack.removeFirst();
        }
        stack.addLast(rec);
        return rec;
    }

    public static void discardEmptyRecord(ServerPlayer player, UndoRecord rec) {
        if (rec == null || !rec.positions.isEmpty()) return;
        ArrayDeque<UndoRecord> stack = undoHistory.get(player.getUUID());
        if (stack != null) {
            stack.removeLastOccurrence(rec);
            if (stack.isEmpty()) undoHistory.remove(player.getUUID());
        }
    }

    private static void mergeIntoList(List<ItemStack> target, ItemStack incoming) {
        if (incoming.isEmpty()) return;
        for (int i = 0; i < target.size(); i++) {
            ItemStack existing = target.get(i);
            if (ItemStack.isSameItemSameComponents(existing, incoming)) {
                existing.grow(incoming.getCount());
                return;
            }
        }
        target.add(incoming);
    }

    private static int getPlayerCurrentXp(Player player) {
        int lvl = Math.max(0, player.experienceLevel);
        int base;
        if (lvl <= 16) {
            base = lvl * lvl + 6 * lvl;
        } else if (lvl <= 31) {
            base = (int) Math.round(2.5 * lvl * lvl - 40.5 * lvl + 360.0);
        } else {
            base = (int) Math.round(4.5 * lvl * lvl - 162.5 * lvl + 2220.0);
        }
        int bar = Math.round(player.experienceProgress * player.getXpNeededForNextLevel());
        return Math.max(0, base + bar);
    }

    /**
     * Survival-safe undo of the player's most recent vein/shaped mining operation.
     * Verifies dimension, clear space (no obstructed blocks or entities), and exact drop/XP return in Survival.
     */
    public static int performUndo(ServerPlayer player) {
        ArrayDeque<UndoRecord> stack = undoHistory.get(player.getUUID());
        if (stack == null || stack.isEmpty()) {
            player.sendSystemMessage(Component.literal("No recent VeinMiner action to undo.").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        UndoRecord rec = stack.peekLast();
        if (rec == null || rec.positions.isEmpty()) {
            stack.pollLast();
            player.sendSystemMessage(Component.literal("No recent VeinMiner action to undo.").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        ServerLevel level = player.level();
        if (!level.dimension().equals(rec.dimension)) {
            player.sendSystemMessage(Component.literal("Switch back to the original dimension to undo this mine.").withStyle(ChatFormatting.RED));
            return 0;
        }

        // 1. Validate every block position is still loaded, clear (air / melted ice water), and free of living entities
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        int count = rec.positions.size();
        for (int i = 0; i < count; i++) {
            long pLong = rec.positions.get(i);
            mut.set(BlockPos.getX(pLong), BlockPos.getY(pLong), BlockPos.getZ(pLong));
            if (!level.isLoaded(mut)) {
                player.sendSystemMessage(Component.literal("Undo cancelled: area is no longer loaded.").withStyle(ChatFormatting.RED));
                return 0;
            }
            BlockState current = level.getBlockState(mut);
            BlockState original = rec.states.get(i);
            boolean replaceable = current.isAir()
                    || (original.getBlock() instanceof IceBlock && current.is(Blocks.WATER));
            if (!replaceable) {
                player.sendSystemMessage(Component.literal("Undo cancelled: space at " + mut.toShortString() + " is obstructed.").withStyle(ChatFormatting.RED));
                return 0;
            }
            if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(mut)).isEmpty()) {
                player.sendSystemMessage(Component.literal("Undo cancelled: an entity is standing in the undo area.").withStyle(ChatFormatting.RED));
                return 0;
            }
        }

        // 2. Survival anti-dupe verification: player must hold all recorded drops AND enough XP
        boolean isCreative = player.isCreative();
        Inventory inv = player.getInventory();
        if (!isCreative) {
            if (rec.recordedXp > 0 && getPlayerCurrentXp(player) < rec.recordedXp) {
                player.sendSystemMessage(Component.literal(
                        "Undo cancelled: need " + rec.recordedXp + " XP to return mined experience."
                ).withStyle(ChatFormatting.RED));
                return 0;
            }
            for (int d = 0; d < rec.recordedDrops.size(); d++) {
                ItemStack needed = rec.recordedDrops.get(d);
                int have = 0;
                for (int slot = 0; slot < inv.getContainerSize(); slot++) {
                    ItemStack inSlot = inv.getItem(slot);
                    if (!inSlot.isEmpty() && ItemStack.isSameItemSameComponents(inSlot, needed)) {
                        have += inSlot.getCount();
                        if (have >= needed.getCount()) break;
                    }
                }
                if (have < needed.getCount()) {
                    player.sendSystemMessage(Component.literal(
                            "Undo cancelled: missing " + (needed.getCount() - have) + "x " + needed.getHoverName().getString() + " in inventory."
                    ).withStyle(ChatFormatting.RED));
                    return 0;
                }
            }

            // Atomically deduct drops & XP
            for (int d = 0; d < rec.recordedDrops.size(); d++) {
                ItemStack needed = rec.recordedDrops.get(d);
                int remaining = needed.getCount();
                for (int slot = 0; slot < inv.getContainerSize() && remaining > 0; slot++) {
                    ItemStack inSlot = inv.getItem(slot);
                    if (!inSlot.isEmpty() && ItemStack.isSameItemSameComponents(inSlot, needed)) {
                        int take = Math.min(remaining, inSlot.getCount());
                        inSlot.shrink(take);
                        remaining -= take;
                    }
                }
            }
            inv.setChanged();
            if (rec.recordedXp > 0) {
                player.giveExperiencePoints(-rec.recordedXp);
            }
        }

        // 3. Restore all blocks cleanly
        stack.pollLast();
        for (int i = 0; i < count; i++) {
            long pLong = rec.positions.get(i);
            BlockPos pos = BlockPos.of(pLong);
            level.setBlock(pos, rec.states.get(i), 3);
        }
        Blocks.STONE.defaultBlockState().getSounds(level).placeSound()
                .ifPresent(s -> level.playSound(null, player.blockPosition(), s.value(), SoundSource.BLOCKS, 0.8F, 1.0F));
        String suffix = (!isCreative && rec.recordedXp > 0) ? " (returned drops & " + rec.recordedXp + " XP)" : "";
        player.sendSystemMessage(Component.literal("VeinMiner Undo: restored " + count + " block" + (count == 1 ? "" : "s") + suffix + ".")
                .withStyle(ChatFormatting.GREEN));
        return count;
    }

    /**
     * Mass Right-Click Tool Handler: while activating VeinMiner, right-clicking with a Hoe (till),
     * Axe (strip logs / scrape copper / remove honeycomb wax), or Shovel (flatten path / extinguish)
     * propagates across the active shape or connected matching surface blocks.
     */
    public static InteractionResult onUseBlock(Player player, Level world, InteractionHand hand, BlockHitResult hit) {
        if (world.isClientSide() || hand != InteractionHand.MAIN_HAND || IS_MASS_USING.get()) {
            return InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer serverPlayer) || !(world instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        VeinMinerConfig cfg = VeinMinerConfig.get();
        if (!cfg.enableMassRightClick || !VeinMiningLogic.isActivationActive(serverPlayer)) {
            return InteractionResult.PASS;
        }
        ItemStack tool = serverPlayer.getMainHandItem();
        if (tool.isEmpty() || !VeinMiningLogic.isMassRightClickTool(tool)) {
            return InteractionResult.PASS;
        }
        if (VeinMiningLogic.isToolBlockedBySafetyNet(serverPlayer)) {
            return InteractionResult.PASS;
        }

        BlockPos origin = hit.getBlockPos();
        BlockState originState = serverLevel.getBlockState(origin);
        if (originState.isAir() || originState.hasBlockEntity()) {
            return InteractionResult.PASS;
        }
        Block originBlock = originState.getBlock();
        Direction face = hit.getDirection();

        // Collect candidate neighbors BEFORE transforming origin so the original block matches cleanly!
        int maxCount = Math.min(cfg.maxVeinSize, MAX_MASS_USE_BLOCKS);
        String activeShape = VeinMiningLogic.getPlayerShapeId(serverPlayer);
        long[] targets = new long[maxCount];
        int count;
        if (!MiningShape.isShapeless(activeShape) && !MiningShape.isPlaneFloodShape(activeShape)) {
            // Use active geometric shape (e.g. 3x3 Flat, 1x2, custom pattern)
            count = MiningShape.collectShapedBlocks(
                    serverLevel, serverPlayer, origin, originState, face,
                    cfg, activeShape, VeinMiningLogic.getPlayerTunnelDepth(serverPlayer), maxCount, targets
            );
        } else if (MiningShape.isPlaneFloodShape(activeShape)) {
            count = MiningShape.collectShapedBlocks(
                    serverLevel, serverPlayer, origin, originState, face,
                    cfg, activeShape, 1, maxCount, targets
            );
        } else {
            // Shapeless mode: Hoe/Shovel flood horizontal plane; Axe floods connected logs/copper!
            if (VeinMiningLogic.isValidAxeTool(tool)) {
                int found = VeinMiningLogic.collectVeinBlocks(serverLevel, origin.getX(), origin.getY(), origin.getZ(), originBlock, maxCount, originState);
                long[] buf = VeinMiningLogic.getLastBfsBuffer();
                count = Math.min(found, maxCount);
                System.arraycopy(buf, 0, targets, 0, count);
            } else {
                count = MiningShape.collectShapedBlocks(
                        serverLevel, serverPlayer, origin, originState, face,
                        cfg, MiningShape.FLAT_HORIZONTAL, 1, maxCount, targets
                );
            }
        }

        IS_MASS_USING.set(true);
        try {
            // Apply to origin first: if vanilla says this tool does nothing on this block, PASS immediately!
            InteractionResult originResult = tool.useOn(new UseOnContext(serverPlayer, hand, hit));
            if (!originResult.consumesAction()) {
                return InteractionResult.PASS;
            }

            BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
            for (int i = 1; i < count; i++) {
                if (tool.isEmpty() || serverPlayer.getMainHandItem() != tool) break;
                if (VeinMiningLogic.isToolBlockedBySafetyNet(serverPlayer)) break;

                long pLong = targets[i];
                mut.set(BlockPos.getX(pLong), BlockPos.getY(pLong), BlockPos.getZ(pLong));
                BlockState st = serverLevel.getBlockState(mut);
                if (st.isAir() || st.hasBlockEntity() || FarmGuard.isFarmBlock(serverLevel, mut)) continue;
                // Only apply to matching block type (or same group) so mass-strip/till never mutates unrelated blocks
                if (st.getBlock() != originBlock) {
                    int g0 = VeinMiningLogic.getBlockGroupId(originBlock);
                    if (g0 <= 0 || VeinMiningLogic.getBlockGroupId(st.getBlock()) != g0) continue;
                }
                BlockPos targetPos = mut.immutable();
                BlockHitResult neighborHit = new BlockHitResult(Vec3.atCenterOf(targetPos), face, targetPos, false);
                tool.useOn(new UseOnContext(serverPlayer, hand, neighborHit));
            }
            return InteractionResult.SUCCESS;
        } finally {
            IS_MASS_USING.set(false);
        }
    }
}
