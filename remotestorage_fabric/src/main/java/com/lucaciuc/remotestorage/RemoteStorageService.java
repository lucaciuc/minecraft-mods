package com.lucaciuc.remotestorage;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.Nameable;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.ArrayList;
import java.util.List;

public final class RemoteStorageService {
    private RemoteStorageService() {}

    public static boolean isTrackableBlock(BlockState state) {
        Block block = state.getBlock();
        return block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof ShulkerBoxBlock;
    }

    public static boolean isShulkerItem(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getItem() instanceof BlockItem bi
                && bi.getBlock() instanceof ShulkerBoxBlock;
    }

    public static String dimensionId(Level level) {
        return level.dimension().identifier().toString();
    }

    public static String shortDimName(String dimId) {
        return switch (dimId) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> {
                int colon = dimId.indexOf(':');
                yield colon >= 0 ? dimId.substring(colon + 1) : dimId;
            }
        };
    }

    public static ServerLevel resolveLevel(MinecraftServer server, String dimId) {
        Identifier id = Identifier.tryParse(dimId);
        if (id == null) {
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        return server.getLevel(key);
    }

    private static int comparePos(BlockPos a, BlockPos b) {
        if (a.getX() != b.getX()) return Integer.compare(a.getX(), b.getX());
        if (a.getY() != b.getY()) return Integer.compare(a.getY(), b.getY());
        return Integer.compare(a.getZ(), b.getZ());
    }

    public static BlockPos canonicalPos(Level level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            Direction connected = ChestBlock.getConnectedDirection(state);
            BlockPos partner = pos.relative(connected);
            return comparePos(pos, partner) <= 0 ? pos : partner;
        }
        return pos;
    }

    private static Container resolveContainer(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof ChestBlock chestBlock) {
            return ChestBlock.getContainer(chestBlock, state, level, pos, true);
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Container container) {
            return container;
        }
        return null;
    }

    private static String resolveLabel(ServerLevel level, BlockPos pos, BlockState state) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Nameable nameable && nameable.hasCustomName() && nameable.getCustomName() != null) {
            return nameable.getCustomName().getString();
        }
        Block block = state.getBlock();
        if (block instanceof TrappedChestBlock) {
            return state.getValue(ChestBlock.TYPE) != ChestType.SINGLE ? "Double Trapped Chest" : "Trapped Chest";
        }
        if (block instanceof ChestBlock) {
            return state.getValue(ChestBlock.TYPE) != ChestType.SINGLE ? "Double Chest" : "Chest";
        }
        if (block instanceof BarrelBlock) {
            return "Barrel";
        }
        if (block instanceof ShulkerBoxBlock) {
            return block.getName().getString();
        }
        return "Storage";
    }

    private static List<RemoteStorageSavedData.SlotItem> snapshotContainer(Container container) {
        List<RemoteStorageSavedData.SlotItem> list = new ArrayList<>();
        int size = container.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty()) {
                list.add(new RemoteStorageSavedData.SlotItem(i, stack.copy()));
            }
        }
        return list;
    }

    /**
     * Indexes or refreshes a container in a currently-loaded chunk.
     */
    public static boolean indexLoadedContainer(ServerLevel level, BlockPos rawPos) {
        if (level == null || !level.getChunkSource().hasChunk(rawPos.getX() >> 4, rawPos.getZ() >> 4)) {
            return false;
        }
        BlockState state = level.getBlockState(rawPos);
        if (!isTrackableBlock(state)) {
            return false;
        }
        String dim = dimensionId(level);
        RemoteStorageSavedData data = RemoteStorageSavedData.get(level.getServer());

        BlockPos canon = rawPos;
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            Direction connected = ChestBlock.getConnectedDirection(state);
            BlockPos partner = rawPos.relative(connected);
            if (!level.getChunkSource().hasChunk(partner.getX() >> 4, partner.getZ() >> 4)) {
                return false;
            }
            if (comparePos(rawPos, partner) <= 0) {
                canon = rawPos;
                data.remove(dim, partner);
            } else {
                canon = partner;
                data.remove(dim, rawPos);
            }
            state = level.getBlockState(canon);
        }

        Container container = resolveContainer(level, canon, state);
        if (container == null) {
            return false;
        }
        String label = resolveLabel(level, canon, state);
        List<RemoteStorageSavedData.SlotItem> items = snapshotContainer(container);
        data.put(new RemoteStorageSavedData.ContainerEntry(dim, canon.immutable(), label, items));
        return true;
    }

    public static void handleContainerBroken(ServerLevel level, BlockPos pos) {
        String dim = dimensionId(level);
        RemoteStorageSavedData data = RemoteStorageSavedData.get(level.getServer());
        data.remove(dim, pos);
        // If this was part of a double chest, re-index any surviving neighbor chest half.
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = pos.relative(dir);
            if (level.getChunkSource().hasChunk(neighbor.getX() >> 4, neighbor.getZ() >> 4)) {
                BlockState neighborState = level.getBlockState(neighbor);
                if (neighborState.getBlock() instanceof ChestBlock) {
                    indexLoadedContainer(level, neighbor);
                }
            }
        }
    }

    public static int scanNearby(ServerPlayer player, int radius) {
        ServerLevel level = player.level();
        int r = Math.clamp(radius, 4, 64);
        BlockPos origin = player.blockPosition();
        int indexed = 0;

        int minX = origin.getX() - r;
        int maxX = origin.getX() + r;
        int minY = Math.max(level.getMinY(), origin.getY() - r);
        int maxY = Math.min(level.getMaxY() - 1, origin.getY() + r);
        int minZ = origin.getZ() - r;
        int maxZ = origin.getZ() + r;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int cx = (minX >> 4); cx <= (maxX >> 4); cx++) {
            for (int cz = (minZ >> 4); cz <= (maxZ >> 4); cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) {
                    continue;
                }
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (BlockPos bePos : chunk.getBlockEntitiesPos()) {
                    if (bePos.getX() >= minX && bePos.getX() <= maxX
                            && bePos.getY() >= minY && bePos.getY() <= maxY
                            && bePos.getZ() >= minZ && bePos.getZ() <= maxZ) {
                        cursor.set(bePos);
                        if (isTrackableBlock(level.getBlockState(cursor))) {
                            if (indexLoadedContainer(level, cursor.immutable())) {
                                indexed++;
                            }
                        }
                    }
                }
            }
        }
        return indexed;
    }

    /**
     * Loads a container on-demand (ONLY when interacting with an unloaded chunk).
     * Never registers permanent chunk tickets so Minecraft unloads the chunk naturally afterwards.
     */
    private static Container accessContainerOnDemand(ServerLevel level, BlockPos pos) {
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        if (!level.getChunkSource().hasChunk(cx, cz)) {
            level.getChunk(cx, cz, ChunkStatus.FULL, true);
        }
        BlockState state = level.getBlockState(pos);
        if (!isTrackableBlock(state)) {
            return null;
        }
        // If double chest crosses a chunk border, briefly load the partner half's chunk too!
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos partner = pos.relative(ChestBlock.getConnectedDirection(state));
            int px = partner.getX() >> 4;
            int pz = partner.getZ() >> 4;
            if (!level.getChunkSource().hasChunk(px, pz)) {
                level.getChunk(px, pz, ChunkStatus.FULL, true);
            }
        }
        return resolveContainer(level, pos, state);
    }

    private static void appendViewsFromSlots(
            List<RemoteStoragePayloads.RemoteItemView> out,
            boolean isEnder,
            String dim,
            BlockPos pos,
            String baseLabel,
            List<RemoteStorageSavedData.SlotItem> slots
    ) {
        for (RemoteStorageSavedData.SlotItem entry : slots) {
            ItemStack stack = entry.stack();
            if (stack.isEmpty()) {
                continue;
            }
            out.add(new RemoteStoragePayloads.RemoteItemView(
                    isEnder, dim, pos, baseLabel, entry.slot(), -1, stack.copy()
            ));
            // Also peek inside any Shulker Box stored inside this container or Ender Chest!
            if (isShulkerItem(stack)) {
                ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
                if (contents != null) {
                    NonNullList<ItemStack> inner = NonNullList.withSize(27, ItemStack.EMPTY);
                    contents.copyInto(inner);
                    String shulkerLabel = baseLabel + " > " + stack.getHoverName().getString();
                    for (int s = 0; s < inner.size(); s++) {
                        ItemStack innerStack = inner.get(s);
                        if (!innerStack.isEmpty()) {
                            out.add(new RemoteStoragePayloads.RemoteItemView(
                                    isEnder, dim, pos, shulkerLabel, entry.slot(), s, innerStack.copy()
                            ));
                        }
                    }
                }
            }
        }
    }

    public static void sendSync(ServerPlayer player, String statusMessage) {
        if (!ServerPlayNetworking.canSend(player, RemoteStoragePayloads.SyncStoragePayload.TYPE)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        RemoteStorageSavedData data = RemoteStorageSavedData.get(server);

        List<RemoteStoragePayloads.ContainerSummary> summaries = new ArrayList<>();
        List<RemoteStoragePayloads.RemoteItemView> items = new ArrayList<>();

        // 1. Live Ender Chest (always live & available in any dimension!)
        Container ender = player.getEnderChestInventory();
        summaries.add(new RemoteStoragePayloads.ContainerSummary(true, "ender", BlockPos.ZERO, "Ender Chest"));
        appendViewsFromSlots(items, true, "ender", BlockPos.ZERO, "[Ender Chest]", snapshotContainer(ender));

        // 2. All tracked containers across all dimensions (refreshing ONLY loaded ones — 0 unloaded chunk loads!)
        List<RemoteStorageSavedData.ContainerEntry> snapshotList = new ArrayList<>(data.allEntries());
        for (RemoteStorageSavedData.ContainerEntry entry : snapshotList) {
            ServerLevel targetLevel = resolveLevel(server, entry.dimension());
            RemoteStorageSavedData.ContainerEntry effective = entry;
            if (targetLevel != null
                    && targetLevel.getChunkSource().hasChunk(entry.pos().getX() >> 4, entry.pos().getZ() >> 4)) {
                if (isTrackableBlock(targetLevel.getBlockState(entry.pos()))) {
                    indexLoadedContainer(targetLevel, entry.pos());
                    RemoteStorageSavedData.ContainerEntry refreshed = data.getEntry(entry.dimension(), entry.pos());
                    if (refreshed != null) {
                        effective = refreshed;
                    }
                } else {
                    data.remove(entry.dimension(), entry.pos());
                    continue;
                }
            }

            String displayLoc = "[" + shortDimName(effective.dimension()) + "] "
                    + effective.label() + " (" + effective.pos().getX() + ", "
                    + effective.pos().getY() + ", " + effective.pos().getZ() + ")";
            summaries.add(new RemoteStoragePayloads.ContainerSummary(
                    false, effective.dimension(), effective.pos(), displayLoc
            ));
            appendViewsFromSlots(items, false, effective.dimension(), effective.pos(), displayLoc, effective.items());
        }

        ServerPlayNetworking.send(player, new RemoteStoragePayloads.SyncStoragePayload(
                data.count() + 1,
                statusMessage,
                summaries,
                items
        ));
    }

    public static void handleTake(ServerPlayer player, RemoteStoragePayloads.TakeItemPayload req) {
        MinecraftServer server = player.level().getServer();
        Container container;
        ServerLevel targetLevel = null;

        if (req.isEnder()) {
            container = player.getEnderChestInventory();
        } else {
            targetLevel = resolveLevel(server, req.dimension());
            if (targetLevel == null) {
                sendSync(player, "Dimension unavailable.");
                return;
            }
            container = accessContainerOnDemand(targetLevel, req.pos());
            if (container == null) {
                RemoteStorageSavedData.get(server).remove(req.dimension(), req.pos());
                sendSync(player, "Container missing — removed from index.");
                return;
            }
        }

        if (req.containerSlot() < 0 || req.containerSlot() >= container.getContainerSize()) {
            sendSync(player, "Slot out of range.");
            return;
        }

        ItemStack extracted = ItemStack.EMPTY;
        int want = Math.max(1, req.amount());

        if (req.shulkerSlot() < 0) {
            ItemStack slotStack = container.getItem(req.containerSlot());
            if (!slotStack.isEmpty()) {
                int take = Math.min(want, slotStack.getCount());
                extracted = slotStack.copyWithCount(take);
                slotStack.shrink(take);
                container.setItem(req.containerSlot(), slotStack.isEmpty() ? ItemStack.EMPTY : slotStack);
                container.setChanged();
            }
        } else {
            ItemStack shulker = container.getItem(req.containerSlot());
            if (isShulkerItem(shulker) && req.shulkerSlot() < 27) {
                NonNullList<ItemStack> inner = NonNullList.withSize(27, ItemStack.EMPTY);
                ItemContainerContents contents = shulker.get(DataComponents.CONTAINER);
                if (contents != null) {
                    contents.copyInto(inner);
                }
                ItemStack target = inner.get(req.shulkerSlot());
                if (!target.isEmpty()) {
                    int take = Math.min(want, target.getCount());
                    extracted = target.copyWithCount(take);
                    target.shrink(take);
                    inner.set(req.shulkerSlot(), target.isEmpty() ? ItemStack.EMPTY : target);
                    boolean anyLeft = inner.stream().anyMatch(s -> !s.isEmpty());
                    if (anyLeft) {
                        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(inner));
                    } else {
                        shulker.remove(DataComponents.CONTAINER);
                    }
                    container.setItem(req.containerSlot(), shulker);
                    container.setChanged();
                }
            }
        }

        if (!req.isEnder() && targetLevel != null) {
            indexLoadedContainer(targetLevel, req.pos());
        }

        if (extracted.isEmpty()) {
            sendSync(player, "Item already moved or empty.");
            return;
        }

        String itemName = extracted.getHoverName().getString();
        int count = extracted.getCount();
        if (!player.getInventory().add(extracted)) {
            Block.popResource(player.level(), player.blockPosition(), extracted);
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.35f, 1.2f);
        sendSync(player, "Took " + count + "x " + itemName);
    }

    private static int insertIntoContainer(Container container, ItemStack toInsert, boolean allowEmptySlot) {
        int remaining = toInsert.getCount();
        int size = container.getContainerSize();

        // Pass 1: merge into existing matching stacks
        for (int i = 0; i < size && remaining > 0; i++) {
            ItemStack slot = container.getItem(i);
            if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, toInsert)) {
                int space = Math.min(slot.getMaxStackSize(), container.getMaxStackSize()) - slot.getCount();
                if (space > 0) {
                    int move = Math.min(space, remaining);
                    slot.grow(move);
                    container.setItem(i, slot);
                    remaining -= move;
                }
            }
        }

        // Pass 2: place into empty slots if allowed
        if (allowEmptySlot && remaining > 0) {
            for (int i = 0; i < size && remaining > 0; i++) {
                if (container.getItem(i).isEmpty() && container.canPlaceItem(i, toInsert)) {
                    int move = Math.min(Math.min(toInsert.getMaxStackSize(), container.getMaxStackSize()), remaining);
                    container.setItem(i, toInsert.copyWithCount(move));
                    remaining -= move;
                }
            }
        }

        int inserted = toInsert.getCount() - remaining;
        if (inserted > 0) {
            container.setChanged();
        }
        return inserted;
    }

    private static boolean snapshotHasMatchingItem(List<RemoteStorageSavedData.SlotItem> items, ItemStack template) {
        for (RemoteStorageSavedData.SlotItem entry : items) {
            if (ItemStack.isSameItemSameComponents(entry.stack(), template)) {
                return true;
            }
        }
        return false;
    }

    private static int trySmartDepositSingle(ServerPlayer player, Inventory inv, int invSlot, int maxAmount, StringBuilder targetOut) {
        ItemStack stack = inv.getItem(invSlot);
        if (stack.isEmpty()) {
            return 0;
        }
        ItemStack probe = stack.copyWithCount(Math.min(Math.max(1, maxAmount), stack.getCount()));

        // 1. Check Ender Chest first if it already holds a matching stack!
        Container ender = player.getEnderChestInventory();
        if (snapshotHasMatchingItem(snapshotContainer(ender), probe)) {
            int moved = insertIntoContainer(ender, probe, true);
            if (moved > 0) {
                stack.shrink(moved);
                inv.setItem(invSlot, stack.isEmpty() ? ItemStack.EMPTY : stack);
                if (targetOut != null) targetOut.append("[Ender Chest]");
                return moved;
            }
        }

        // 2. Scan indexed chests/barrels that already hold a matching item!
        MinecraftServer server = player.level().getServer();
        RemoteStorageSavedData data = RemoteStorageSavedData.get(server);
        for (RemoteStorageSavedData.ContainerEntry entry : data.allEntries()) {
            if (!snapshotHasMatchingItem(entry.items(), probe)) {
                continue;
            }
            ServerLevel targetLevel = resolveLevel(server, entry.dimension());
            if (targetLevel == null) {
                continue;
            }
            Container container = accessContainerOnDemand(targetLevel, entry.pos());
            if (container == null) {
                data.remove(entry.dimension(), entry.pos());
                continue;
            }
            // Don't put Shulker Boxes inside Shulker Box blocks!
            if (isShulkerItem(probe) && targetLevel.getBlockState(entry.pos()).getBlock() instanceof ShulkerBoxBlock) {
                continue;
            }
            int moved = insertIntoContainer(container, probe, true);
            if (moved > 0) {
                stack.shrink(moved);
                inv.setItem(invSlot, stack.isEmpty() ? ItemStack.EMPTY : stack);
                indexLoadedContainer(targetLevel, entry.pos());
                if (targetOut != null) {
                    targetOut.append("[").append(shortDimName(entry.dimension())).append("] ").append(entry.label());
                }
                return moved;
            }
        }
        return 0;
    }

    public static void handleDeposit(ServerPlayer player, RemoteStoragePayloads.DepositItemPayload req) {
        Inventory inv = player.getInventory();
        MinecraftServer server = player.level().getServer();

        if (req.quickStackAll()) {
            int totalItems = 0;
            int stacksTouched = 0;
            // Quick-stack main inventory slots 9..35 (leave hotbar 0..8 untouched!).
            for (int slot = 9; slot < 36; slot++) {
                ItemStack s = inv.getItem(slot);
                if (!s.isEmpty()) {
                    int moved = trySmartDepositSingle(player, inv, slot, s.getCount(), null);
                    if (moved > 0) {
                        totalItems += moved;
                        stacksTouched++;
                    }
                }
            }
            if (totalItems > 0) {
                player.level().playSound(null, player.blockPosition(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.5f, 1.1f);
                sendSync(player, "Quick-stacked " + totalItems + " items (" + stacksTouched + " stacks)!");
            } else {
                sendSync(player, "No matching chests with free space found.");
            }
            return;
        }

        int slot = req.playerInvSlot();
        if (slot < 0 || slot >= 36) {
            return;
        }
        ItemStack source = inv.getItem(slot);
        if (source.isEmpty()) {
            sendSync(player, "Inventory slot is empty.");
            return;
        }
        String itemName = source.getHoverName().getString();
        int want = Math.min(Math.max(1, req.amount()), source.getCount());

        if (req.smartMatch()) {
            StringBuilder where = new StringBuilder();
            int moved = trySmartDepositSingle(player, inv, slot, want, where);
            if (moved > 0) {
                player.level().playSound(null, player.blockPosition(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.5f, 1.1f);
                sendSync(player, "Stored " + moved + "x " + itemName + " -> " + where);
            } else {
                sendSync(player, "No chest already has " + itemName + " (pick a target chest!).");
            }
            return;
        }

        // Explicit target container
        Container targetContainer;
        ServerLevel targetLevel = null;
        String targetLabel;

        if (req.targetEnder()) {
            targetContainer = player.getEnderChestInventory();
            targetLabel = "[Ender Chest]";
        } else {
            targetLevel = resolveLevel(server, req.targetDim());
            if (targetLevel == null) {
                sendSync(player, "Target dimension unavailable.");
                return;
            }
            targetContainer = accessContainerOnDemand(targetLevel, req.targetPos());
            if (targetContainer == null) {
                RemoteStorageSavedData.get(server).remove(req.targetDim(), req.targetPos());
                sendSync(player, "Target container missing — removed.");
                return;
            }
            if (isShulkerItem(source) && targetLevel.getBlockState(req.targetPos()).getBlock() instanceof ShulkerBoxBlock) {
                sendSync(player, "Cannot place a Shulker Box inside another Shulker Box.");
                return;
            }
            targetLabel = "[" + shortDimName(req.targetDim()) + "] " + resolveLabel(targetLevel, req.targetPos(), targetLevel.getBlockState(req.targetPos()));
        }

        int moved = insertIntoContainer(targetContainer, source.copyWithCount(want), true);
        if (moved > 0) {
            source.shrink(moved);
            inv.setItem(slot, source.isEmpty() ? ItemStack.EMPTY : source);
            if (!req.targetEnder() && targetLevel != null) {
                indexLoadedContainer(targetLevel, req.targetPos());
            }
            player.level().playSound(null, player.blockPosition(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.5f, 1.1f);
            sendSync(player, "Stored " + moved + "x " + itemName + " -> " + targetLabel);
        } else {
            sendSync(player, targetLabel + " is full!");
        }
    }
}
