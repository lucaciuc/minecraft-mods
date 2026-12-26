package com.lucaciuc.bulkoresmelter;

import com.lucaciuc.bulkoresmelter.mixin.AbstractFurnaceBlockEntityAccessor;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipePropertySet;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BulkOreSmelterHelper {
    public static final int MAX_CLUSTER_SIZE = 64;
    private static final int MAX_MANHATTAN_RADIUS = 24;

    private static final Map<UUID, Boolean> GROUP_ENABLED_BY_PLAYER = new ConcurrentHashMap<>();

    private BulkOreSmelterHelper() {}

    public static boolean isGroupEnabled(Player player) {
        if (player == null) {
            return true;
        }
        return GROUP_ENABLED_BY_PLAYER.getOrDefault(player.getUUID(), Boolean.TRUE);
    }

    public static boolean toggleGroupEnabled(Player player) {
        if (player == null) {
            return true;
        }
        boolean next = !isGroupEnabled(player);
        GROUP_ENABLED_BY_PLAYER.put(player.getUUID(), next);
        return next;
    }

    public static boolean isClusterFurnace(BlockEntity be) {
        return be instanceof AbstractFurnaceBlockEntity && !(be instanceof SmokerBlockEntity);
    }

    public static boolean isFurnaceFueled(AbstractFurnaceBlockEntity furnace) {
        if (((AbstractFurnaceBlockEntityAccessor) furnace).bulkoresmelter$getLitTimeRemaining() > 0) {
            return true;
        }
        return !furnace.getItem(1).isEmpty();
    }

    public static boolean isSmeltableOre(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty() || stack.getMaxStackSize() <= 1 || stack.isDamageableItem()) {
            return false;
        }
        return level.recipeAccess().propertySet(RecipePropertySet.BLAST_FURNACE_INPUT).test(stack);
    }

    public static List<AbstractFurnaceBlockEntity> findCluster(ServerLevel level, AbstractFurnaceBlockEntity origin) {
        List<AbstractFurnaceBlockEntity> result = new ArrayList<>();
        BlockPos startPos = origin.getBlockPos();
        LongOpenHashSet visited = new LongOpenHashSet(32);
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue(32);

        long startKey = startPos.asLong();
        visited.add(startKey);
        queue.enqueue(startKey);
        result.add(origin);

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int ox = startPos.getX();
        int oy = startPos.getY();
        int oz = startPos.getZ();

        while (!queue.isEmpty() && result.size() < MAX_CLUSTER_SIZE) {
            long packed = queue.dequeueLong();
            int cx = BlockPos.getX(packed);
            int cy = BlockPos.getY(packed);
            int cz = BlockPos.getZ(packed);

            for (int dy = -1; dy <= 1 && result.size() < MAX_CLUSTER_SIZE; dy++) {
                int ny = cy + dy;
                for (int dx = -1; dx <= 1 && result.size() < MAX_CLUSTER_SIZE; dx++) {
                    int nx = cx + dx;
                    for (int dz = -1; dz <= 1 && result.size() < MAX_CLUSTER_SIZE; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        int nz = cz + dz;
                        if (Math.abs(nx - ox) + Math.abs(ny - oy) + Math.abs(nz - oz) > MAX_MANHATTAN_RADIUS) {
                            continue;
                        }
                        long nKey = BlockPos.asLong(nx, ny, nz);
                        if (!visited.add(nKey)) {
                            continue;
                        }
                        cursor.set(nx, ny, nz);
                        if (!level.isLoaded(cursor)) {
                            continue;
                        }
                        BlockEntity be = level.getBlockEntity(cursor);
                        if (isClusterFurnace(be)) {
                            result.add((AbstractFurnaceBlockEntity) be);
                            queue.enqueue(nKey);
                        }
                    }
                }
            }
        }

        // Spatial wall order: keep furnaces neatly ordered along Y, then X, then Z.
        result.sort(Comparator.comparingInt((AbstractFurnaceBlockEntity f) -> f.getBlockPos().getY())
                .thenComparingInt(f -> f.getBlockPos().getX())
                .thenComparingInt(f -> f.getBlockPos().getZ()));
        return result;
    }

    private record ItemKey(Item item, DataComponentPatch patch) {
        static ItemKey of(ItemStack stack) {
            return new ItemKey(stack.getItem(), stack.getComponentsPatch());
        }
    }

    private static final class OreGroup {
        final ItemKey key;
        final ItemStack template;
        final ItemStack resultSample;
        final int cookTime;
        final int maxStack;
        final boolean clickedType;
        int originAdded;
        int cursorCount;
        int invCount;
        int remainingToPlace;
        final List<FurnaceSlotPlan> assigned = new ArrayList<>();

        OreGroup(ItemKey key, ItemStack template, ItemStack resultSample, int cookTime, boolean clickedType) {
            this.key = key;
            this.template = template.copyWithCount(1);
            this.resultSample = resultSample;
            this.cookTime = Math.max(1, cookTime);
            this.maxStack = Math.max(1, template.getMaxStackSize());
            this.clickedType = clickedType;
        }

        int totalPool() {
            return originAdded + cursorCount + invCount;
        }

        long remainingWorkload() {
            return (long) remainingToPlace * (long) cookTime;
        }

        int assignedSpeedSum() {
            int sum = 0;
            for (FurnaceSlotPlan p : assigned) {
                sum += p.speedWeight;
            }
            return sum;
        }
    }

    private static final class FurnaceSlotPlan {
        final AbstractFurnaceBlockEntity furnace;
        final boolean isOrigin;
        final boolean isBlast;
        final boolean isFueled;
        final int speedWeight;
        final ItemStack existingInput;
        final int existingCount;
        final ItemStack existingOutput;
        OreGroup ownerGroup;
        int addedCount;

        FurnaceSlotPlan(AbstractFurnaceBlockEntity furnace, boolean isOrigin, int originBeforeCount, ItemStack originBeforeItem) {
            this.furnace = furnace;
            this.isOrigin = isOrigin;
            this.isBlast = furnace instanceof BlastFurnaceBlockEntity;
            this.isFueled = isFurnaceFueled(furnace);
            this.speedWeight = this.isBlast ? 2 : 1;
            if (isOrigin) {
                this.existingCount = originBeforeCount;
                this.existingInput = originBeforeCount > 0 ? originBeforeItem.copyWithCount(originBeforeCount) : ItemStack.EMPTY;
            } else {
                ItemStack in = furnace.getItem(0);
                this.existingCount = in.getCount();
                this.existingInput = in;
            }
            this.existingOutput = furnace.getItem(2);
        }

        boolean outputCompatible(OreGroup group) {
            if (existingOutput.isEmpty() || group.resultSample.isEmpty()) {
                return true;
            }
            return ItemStack.isSameItemSameComponents(existingOutput, group.resultSample)
                    && existingOutput.getCount() < existingOutput.getMaxStackSize();
        }

        boolean inputMatches(OreGroup group) {
            return existingCount > 0 && ItemStack.isSameItemSameComponents(existingInput, group.template);
        }

        boolean isInputEmpty() {
            return existingCount == 0;
        }

        int freeCapacity(OreGroup group) {
            return Math.max(0, group.maxStack - (existingCount + addedCount));
        }
    }

    public static boolean tryDistribute(
            ServerPlayer player,
            AbstractFurnaceMenu menu,
            FurnaceClusterAccess access,
            int originBeforeCount,
            ItemStack originBeforeItem
    ) {
        if (!isGroupEnabled(player)) {
            return false;
        }
        if (!(access.bulkoresmelter$getFurnaceContainer() instanceof AbstractFurnaceBlockEntity origin) || !isClusterFurnace(origin)) {
            return false;
        }
        if (!(origin.getLevel() instanceof ServerLevel level)) {
            return false;
        }

        ItemStack originNow = origin.getItem(0);
        if (originNow.isEmpty() || !isSmeltableOre(level, originNow)) {
            return false;
        }
        boolean sameAsBefore = originBeforeCount > 0 && ItemStack.isSameItemSameComponents(originNow, originBeforeItem);
        int effectiveBeforeCount = sameAsBefore ? originBeforeCount : 0;
        ItemStack effectiveBeforeItem = sameAsBefore ? originBeforeItem : ItemStack.EMPTY;
        if (originNow.getCount() <= effectiveBeforeCount) {
            return false;
        }

        List<AbstractFurnaceBlockEntity> cluster = findCluster(level, origin);
        if (cluster.size() < 2) {
            return false;
        }

        int originAdded = originNow.getCount() - effectiveBeforeCount;
        ItemKey clickedKey = ItemKey.of(originNow);

        // Build ore groups from originAdded + cursor + player main inventory (0..35).
        Map<ItemKey, OreGroup> groupMap = new LinkedHashMap<>();
        OreGroup clickedGroup = getOrCreateGroup(level, groupMap, originNow, true);
        if (clickedGroup == null) {
            return false;
        }
        clickedGroup.originAdded = originAdded;

        ItemStack carried = menu.getCarried();
        if (isSmeltableOre(level, carried)) {
            OreGroup g = getOrCreateGroup(level, groupMap, carried, ItemKey.of(carried).equals(clickedKey));
            if (g != null) {
                g.cursorCount += carried.getCount();
            }
        }

        Inventory inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (isSmeltableOre(level, stack)) {
                OreGroup g = getOrCreateGroup(level, groupMap, stack, ItemKey.of(stack).equals(clickedKey));
                if (g != null) {
                    g.invCount += stack.getCount();
                }
            }
        }

        List<OreGroup> groups = new ArrayList<>();
        int totalAvailable = 0;
        for (OreGroup g : groupMap.values()) {
            g.remainingToPlace = g.totalPool();
            if (g.remainingToPlace > 0) {
                groups.add(g);
                totalAvailable += g.remainingToPlace;
            }
        }
        if (totalAvailable <= 1) {
            return false;
        }

        // Sort: clicked ore first, then highest cookTime (raw ore blocks first), then highest workload.
        groups.sort((a, b) -> {
            if (a.clickedType != b.clickedType) {
                return a.clickedType ? -1 : 1;
            }
            int cmpCook = Integer.compare(b.cookTime, a.cookTime);
            if (cmpCook != 0) {
                return cmpCook;
            }
            return Long.compare(b.remainingWorkload(), a.remainingWorkload());
        });

        List<FurnaceSlotPlan> plans = new ArrayList<>(cluster.size());
        FurnaceSlotPlan originPlan = null;
        int fueledCount = 0;
        for (AbstractFurnaceBlockEntity f : cluster) {
            boolean isOrigin = f == origin;
            FurnaceSlotPlan plan = new FurnaceSlotPlan(f, isOrigin, effectiveBeforeCount, effectiveBeforeItem);
            plans.add(plan);
            if (isOrigin) {
                originPlan = plan;
            }
            if (plan.isFueled) {
                fueledCount++;
            }
        }

        // Anchor the opened furnace to the clicked ore group so the open GUI reflects the balanced load.
        if (originPlan != null && originPlan.outputCompatible(clickedGroup) && (originPlan.isInputEmpty() || originPlan.inputMatches(clickedGroup))) {
            originPlan.ownerGroup = clickedGroup;
            clickedGroup.assigned.add(originPlan);
        }

        boolean useFueledTierFirst = fueledCount >= 2;
        if (useFueledTierFirst) {
            runAssignmentPass(plans, groups, true);
            boolean anyRemaining = false;
            for (OreGroup g : groups) {
                if (g.remainingToPlace > 0) {
                    anyRemaining = true;
                    break;
                }
            }
            if (anyRemaining) {
                runAssignmentPass(plans, groups, false);
            }
        } else {
            runAssignmentPass(plans, groups, false);
        }

        // Verify that something meaningful actually changes (beyond leaving everything in origin alone).
        int totalPlaced = 0;
        int touchedFurnaces = 0;
        int touchedBlast = 0;
        int touchedRegular = 0;
        boolean touchedOtherThanOrigin = false;
        for (FurnaceSlotPlan p : plans) {
            if (p.addedCount > 0) {
                totalPlaced += p.addedCount;
                touchedFurnaces++;
                if (p.isBlast) {
                    touchedBlast++;
                } else {
                    touchedRegular++;
                }
                if (!p.isOrigin) {
                    touchedOtherThanOrigin = true;
                }
            }
        }
        if (totalPlaced <= 0 || !touchedOtherThanOrigin) {
            return false;
        }

        // Commit phase with strict 1-to-1 conservation:
        // 1) Restore origin slot 0 to its pre-click count first (originAdded is now accounted in clickedGroup).
        if (effectiveBeforeCount <= 0) {
            origin.setItem(0, ItemStack.EMPTY);
        } else {
            origin.setItem(0, effectiveBeforeItem.copyWithCount(effectiveBeforeCount));
        }

        // 2) Deduct exact allocated counts per group from (originAdded -> cursor -> player inventory).
        for (OreGroup g : groups) {
            int allocated = 0;
            for (FurnaceSlotPlan p : g.assigned) {
                allocated += p.addedCount;
            }

            int need = allocated;
            int fromOrigin = Math.min(need, g.originAdded);
            need -= fromOrigin;
            int leftoverOrigin = g.originAdded - fromOrigin;

            if (need > 0 && !carried.isEmpty() && ItemKey.of(carried).equals(g.key)) {
                int take = Math.min(need, carried.getCount());
                carried.shrink(take);
                if (carried.isEmpty()) {
                    menu.setCarried(ItemStack.EMPTY);
                    carried = ItemStack.EMPTY;
                }
                need -= take;
            }

            if (need > 0) {
                for (int i = 0; i < 36 && need > 0; i++) {
                    ItemStack stack = inv.getItem(i);
                    if (!stack.isEmpty() && ItemKey.of(stack).equals(g.key)) {
                        int take = Math.min(need, stack.getCount());
                        stack.shrink(take);
                        if (stack.isEmpty()) {
                            inv.setItem(i, ItemStack.EMPTY);
                        }
                        need -= take;
                    }
                }
            }

            // Safety guard: return any unused originAdded back to origin (never lose an item).
            if (leftoverOrigin > 0 && originPlan != null) {
                ItemStack cur = origin.getItem(0);
                if (cur.isEmpty()) {
                    origin.setItem(0, g.template.copyWithCount(leftoverOrigin));
                } else {
                    cur.grow(leftoverOrigin);
                }
            }
        }

        // 3) Apply all furnace additions.
        for (FurnaceSlotPlan p : plans) {
            if (p.addedCount > 0 && p.ownerGroup != null) {
                ItemStack cur = p.furnace.getItem(0);
                if (cur.isEmpty()) {
                    p.furnace.setItem(0, p.ownerGroup.template.copyWithCount(p.addedCount));
                } else {
                    cur.grow(p.addedCount);
                    p.furnace.setItem(0, cur);
                }
                p.furnace.setChanged();
            }
        }

        origin.setChanged();
        inv.setChanged();
        menu.broadcastChanges();

        StringBuilder msg = new StringBuilder();
        msg.append("Sorted & distributed ").append(totalPlaced).append(" ore")
                .append(totalPlaced == 1 ? "" : "s")
                .append(" across ").append(touchedFurnaces).append(" furnace")
                .append(touchedFurnaces == 1 ? "" : "s");
        if (touchedBlast > 0 && touchedRegular > 0) {
            msg.append(" (").append(touchedBlast).append(" Blast, ").append(touchedRegular).append(" Regular)");
        } else if (touchedBlast > 0) {
            msg.append(" (Blast)");
        }
        player.sendOverlayMessage(Component.literal(msg.toString()).withStyle(ChatFormatting.GREEN));
        return true;
    }

    private static final class FuelSlotPlan {
        final AbstractFurnaceBlockEntity furnace;
        final boolean isOrigin;
        final boolean isBlast;
        final boolean hasOre;
        final int existingFuelCount;
        final long existingBurnTicks;
        final long neededBurnTicks;
        int addedCount;

        FuelSlotPlan(
                AbstractFurnaceBlockEntity furnace,
                boolean isOrigin,
                boolean isBlast,
                boolean hasOre,
                int existingFuelCount,
                long existingBurnTicks,
                long neededBurnTicks
        ) {
            this.furnace = furnace;
            this.isOrigin = isOrigin;
            this.isBlast = isBlast;
            this.hasOre = hasOre;
            this.existingFuelCount = existingFuelCount;
            this.existingBurnTicks = existingBurnTicks;
            this.neededBurnTicks = neededBurnTicks;
        }

        int freeCapacity(int maxStack) {
            return Math.max(0, maxStack - (existingFuelCount + addedCount));
        }

        long currentTotalBurnTicks(int itemBurnTicks) {
            return existingBurnTicks + (long) addedCount * itemBurnTicks;
        }
    }

    /**
     * Distributes the exact fuel item placed into slot 1 across the connected furnace cluster.
     * Pulls only matching fuel items (so placing Coal never consumes planks/sticks/chests),
     * prioritizes furnaces that currently have ores waiting proportionally to their burn need,
     * and preserves strict 1-to-1 item conservation.
     */
    public static boolean tryDistributeFuel(
            ServerPlayer player,
            AbstractFurnaceMenu menu,
            FurnaceClusterAccess access,
            int originBeforeFuelCount,
            ItemStack originBeforeFuelItem
    ) {
        if (!isGroupEnabled(player)) {
            return false;
        }
        if (!(access.bulkoresmelter$getFurnaceContainer() instanceof AbstractFurnaceBlockEntity origin) || !isClusterFurnace(origin)) {
            return false;
        }
        if (!(origin.getLevel() instanceof ServerLevel level)) {
            return false;
        }

        ItemStack originNow = origin.getItem(1);
        if (originNow.isEmpty() || originNow.getMaxStackSize() <= 1 || originNow.isDamageableItem()) {
            return false;
        }
        int itemBurnTicks = ((AbstractFurnaceBlockEntityAccessor) origin).bulkoresmelter$getBurnDuration(level, originNow);
        if (itemBurnTicks <= 0) {
            return false;
        }

        boolean sameAsBefore = originBeforeFuelCount > 0 && ItemStack.isSameItemSameComponents(originNow, originBeforeFuelItem);
        int effectiveBeforeCount = sameAsBefore ? originBeforeFuelCount : 0;
        ItemStack effectiveBeforeItem = sameAsBefore ? originBeforeFuelItem : ItemStack.EMPTY;
        if (originNow.getCount() <= effectiveBeforeCount) {
            return false;
        }

        List<AbstractFurnaceBlockEntity> cluster = findCluster(level, origin);
        if (cluster.size() < 2) {
            return false;
        }

        ItemStack template = originNow.copyWithCount(1);
        int maxStack = Math.max(1, template.getMaxStackSize());
        int originAdded = originNow.getCount() - effectiveBeforeCount;
        int totalAvailable = originAdded;

        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty() && ItemStack.isSameItemSameComponents(carried, template)) {
            totalAvailable += carried.getCount();
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, template)) {
                totalAvailable += s.getCount();
            }
        }
        if (totalAvailable <= 1) {
            return false;
        }

        List<FuelSlotPlan> eligible = new ArrayList<>(cluster.size());
        List<FuelSlotPlan> loaded = new ArrayList<>();
        for (AbstractFurnaceBlockEntity f : cluster) {
            boolean isOrigin = (f == origin);
            int curFuelCount = isOrigin ? effectiveBeforeCount : f.getItem(1).getCount();
            ItemStack curFuelStack = isOrigin
                    ? (effectiveBeforeCount > 0 ? effectiveBeforeItem : ItemStack.EMPTY)
                    : f.getItem(1);
            if (curFuelCount > 0 && !ItemStack.isSameItemSameComponents(curFuelStack, template)) {
                continue; // Never overwrite a different fuel type.
            }
            if (curFuelCount >= maxStack) {
                continue;
            }
            boolean isBlast = f instanceof BlastFurnaceBlockEntity;
            int litLeft = Math.max(0, ((AbstractFurnaceBlockEntityAccessor) f).bulkoresmelter$getLitTimeRemaining());
            int curFuelBurn = curFuelCount > 0 ? ((AbstractFurnaceBlockEntityAccessor) f).bulkoresmelter$getBurnDuration(level, curFuelStack) : 0;
            long existingBurn = litLeft + (long) curFuelCount * curFuelBurn;

            ItemStack ore = f.getItem(0);
            boolean hasOre = !ore.isEmpty();
            long neededBurn = 0L;
            if (hasOre) {
                int cookTime = getFurnaceCookTime(level, f, ore);
                neededBurn = (long) ore.getCount() * cookTime;
            }
            FuelSlotPlan plan = new FuelSlotPlan(f, isOrigin, isBlast, hasOre, curFuelCount, existingBurn, neededBurn);
            eligible.add(plan);
            if (hasOre) {
                loaded.add(plan);
            }
        }
        if (eligible.isEmpty()) {
            return false;
        }

        int remaining = totalAvailable;
        List<FuelSlotPlan> primaryTarget = loaded.isEmpty() ? eligible : loaded;

        // Pass 1: Cover each ore-loaded furnace's exact remaining burn deficit (most-starved first).
        if (!loaded.isEmpty()) {
            while (remaining > 0) {
                FuelSlotPlan best = null;
                double bestCoverage = Double.MAX_VALUE;
                for (FuelSlotPlan p : loaded) {
                    if (p.freeCapacity(maxStack) <= 0) continue;
                    long curBurn = p.currentTotalBurnTicks(itemBurnTicks);
                    if (curBurn >= p.neededBurnTicks) continue;
                    double cov = (double) curBurn / (double) Math.max(1L, p.neededBurnTicks);
                    if (cov < bestCoverage - 1e-9 || (Math.abs(cov - bestCoverage) <= 1e-9 && best != null && p.isBlast && !best.isBlast)) {
                        bestCoverage = cov;
                        best = p;
                    }
                }
                if (best == null) break;
                best.addedCount++;
                remaining--;
            }
        }

        // Pass 2: Spread any remaining fuel evenly across primary targets (loaded furnaces, or whole cluster if empty).
        while (remaining > 0) {
            FuelSlotPlan best = null;
            int minCount = Integer.MAX_VALUE;
            for (FuelSlotPlan p : primaryTarget) {
                if (p.freeCapacity(maxStack) <= 0) continue;
                int total = p.existingFuelCount + p.addedCount;
                if (total < minCount || (total == minCount && best != null && p.isBlast && !best.isBlast)) {
                    minCount = total;
                    best = p;
                }
            }
            if (best == null) break;
            best.addedCount++;
            remaining--;
        }

        int totalPlaced = 0;
        int touchedFurnaces = 0;
        int touchedBlast = 0;
        int touchedRegular = 0;
        boolean touchedOtherThanOrigin = false;
        FuelSlotPlan originPlan = null;
        for (FuelSlotPlan p : eligible) {
            if (p.isOrigin) originPlan = p;
            if (p.addedCount > 0) {
                totalPlaced += p.addedCount;
                touchedFurnaces++;
                if (p.isBlast) touchedBlast++;
                else touchedRegular++;
                if (!p.isOrigin) touchedOtherThanOrigin = true;
            }
        }
        if (totalPlaced <= 0 || !touchedOtherThanOrigin) {
            return false;
        }

        // Strict 1-to-1 conservation commit:
        // 1) Restore origin slot 1 to its pre-click state first.
        if (effectiveBeforeCount <= 0) {
            origin.setItem(1, ItemStack.EMPTY);
        } else {
            origin.setItem(1, effectiveBeforeItem.copyWithCount(effectiveBeforeCount));
        }

        // 2) Deduct exact totalPlaced from (originAdded -> cursor -> player inventory).
        int need = totalPlaced;
        int fromOrigin = Math.min(need, originAdded);
        need -= fromOrigin;
        int leftoverOrigin = originAdded - fromOrigin;

        if (need > 0 && !carried.isEmpty() && ItemStack.isSameItemSameComponents(carried, template)) {
            int take = Math.min(need, carried.getCount());
            carried.shrink(take);
            if (carried.isEmpty()) {
                menu.setCarried(ItemStack.EMPTY);
                carried = ItemStack.EMPTY;
            }
            need -= take;
        }
        if (need > 0) {
            for (int i = 0; i < 36 && need > 0; i++) {
                ItemStack s = inv.getItem(i);
                if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, template)) {
                    int take = Math.min(need, s.getCount());
                    s.shrink(take);
                    if (s.isEmpty()) {
                        inv.setItem(i, ItemStack.EMPTY);
                    }
                    need -= take;
                }
            }
        }
        if (leftoverOrigin > 0 && originPlan != null) {
            ItemStack cur = origin.getItem(1);
            if (cur.isEmpty()) {
                origin.setItem(1, template.copyWithCount(leftoverOrigin));
            } else {
                cur.grow(leftoverOrigin);
            }
        }

        // 3) Apply fuel additions.
        for (FuelSlotPlan p : eligible) {
            if (p.addedCount > 0) {
                ItemStack cur = p.furnace.getItem(1);
                if (cur.isEmpty()) {
                    p.furnace.setItem(1, template.copyWithCount(p.addedCount));
                } else {
                    cur.grow(p.addedCount);
                    p.furnace.setItem(1, cur);
                }
                p.furnace.setChanged();
            }
        }

        origin.setChanged();
        inv.setChanged();
        menu.broadcastChanges();

        String fuelName = template.getHoverName().getString();
        StringBuilder msg = new StringBuilder();
        msg.append("Distributed ").append(totalPlaced).append(" ").append(fuelName)
                .append(" across ").append(touchedFurnaces).append(" furnace")
                .append(touchedFurnaces == 1 ? "" : "s");
        if (touchedBlast > 0 && touchedRegular > 0) {
            msg.append(" (").append(touchedBlast).append(" Blast, ").append(touchedRegular).append(" Regular)");
        } else if (touchedBlast > 0) {
            msg.append(" (Blast)");
        }
        player.sendOverlayMessage(Component.literal(msg.toString()).withStyle(ChatFormatting.GOLD));
        return true;
    }

    /**
     * Auto-collects smelted outputs (with all XP orbs spawned right at the player) or pulls matching
     * ore/fuel stacks out of every connected furnace in the cluster when group mode is ON.
     */
    public static void tryCollect(
            ServerPlayer player,
            AbstractFurnaceMenu menu,
            FurnaceClusterAccess access,
            int beforeInCount,
            ItemStack beforeInItem,
            int beforeFuelCount,
            ItemStack beforeFuelItem,
            int beforeOutCount,
            ItemStack beforeOutItem
    ) {
        if (!isGroupEnabled(player)) {
            return;
        }
        if (!(access.bulkoresmelter$getFurnaceContainer() instanceof AbstractFurnaceBlockEntity origin) || !isClusterFurnace(origin)) {
            return;
        }
        if (!(origin.getLevel() instanceof ServerLevel level)) {
            return;
        }

        // Priority 1: Output slot 2 decreased -> collect all finished outputs (+XP) across the cluster!
        int targetSlot = -1;
        ItemStack matchTemplate = ItemStack.EMPTY;
        if (beforeOutCount > 0 && origin.getItem(2).getCount() < beforeOutCount) {
            targetSlot = 2;
        } else if (beforeInCount > 0 && origin.getItem(0).isEmpty()) {
            // Priority 2: Input ore slot 0 fully cleared -> collect matching ores from the cluster.
            targetSlot = 0;
            matchTemplate = beforeInItem;
        } else if (beforeFuelCount > 0 && origin.getItem(1).isEmpty()) {
            // Priority 3: Fuel slot 1 fully cleared -> collect matching fuel from the cluster.
            targetSlot = 1;
            matchTemplate = beforeFuelItem;
        }
        if (targetSlot < 0) {
            return;
        }

        List<AbstractFurnaceBlockEntity> cluster = findCluster(level, origin);
        if (cluster.size() < 2) {
            return;
        }

        Inventory inv = player.getInventory();
        int totalCollected = 0;
        int touchedFurnaces = 0;
        boolean fullInv = false;
        String collectedLabel = matchTemplate.isEmpty() ? "" : matchTemplate.getHoverName().getString();

        for (AbstractFurnaceBlockEntity f : cluster) {
            if (f == origin) {
                continue;
            }
            ItemStack cur = f.getItem(targetSlot);
            if (cur.isEmpty()) {
                continue;
            }
            if (!matchTemplate.isEmpty() && !ItemStack.isSameItemSameComponents(cur, matchTemplate)) {
                continue;
            }

            ItemStack moving = cur.copy();
            int beforeMove = moving.getCount();
            inv.add(moving);
            int moved = beforeMove - moving.getCount();
            if (moved > 0) {
                f.setItem(targetSlot, moving.isEmpty() ? ItemStack.EMPTY : moving);
                f.setChanged();
                totalCollected += moved;
                touchedFurnaces++;
                if (targetSlot == 2) {
                    // Pay out the smelting XP at the player and clear the furnace's record of it, like taking the
                    // output by hand does. Without the clear, the same XP was paid again on every collect.
                    f.awardUsedRecipesAndPopExperience(player);
                }
            }
            if (!moving.isEmpty()) {
                fullInv = true;
            }
        }

        if (totalCollected <= 0) {
            return;
        }

        inv.setChanged();
        menu.broadcastChanges();

        ChatFormatting color = switch (targetSlot) {
            case 2 -> ChatFormatting.GREEN;
            case 0 -> ChatFormatting.AQUA;
            default -> ChatFormatting.GOLD;
        };
        String what = (targetSlot == 2) ? ("item" + (totalCollected == 1 ? "" : "s") + " (+XP)") : collectedLabel;
        String suffix = fullInv ? " (inventory full)" : "";
        player.sendOverlayMessage(Component.literal(
                "Collected " + totalCollected + " " + what + " from " + touchedFurnaces
                        + " furnace" + (touchedFurnaces == 1 ? "" : "s") + suffix
        ).withStyle(color));
    }

    private static int getFurnaceCookTime(ServerLevel level, AbstractFurnaceBlockEntity furnace, ItemStack ore) {
        SingleRecipeInput input = new SingleRecipeInput(ore.copyWithCount(1));
        if (furnace instanceof BlastFurnaceBlockEntity) {
            Optional<RecipeHolder<BlastingRecipe>> holder = level.recipeAccess().getRecipeFor(RecipeType.BLASTING, input, level);
            if (holder.isPresent()) {
                return Math.max(1, holder.get().value().cookingTime());
            }
            return 100;
        }
        Optional<RecipeHolder<SmeltingRecipe>> holder = level.recipeAccess().getRecipeFor(RecipeType.SMELTING, input, level);
        if (holder.isPresent()) {
            return Math.max(1, holder.get().value().cookingTime());
        }
        return 200;
    }

    private static void runAssignmentPass(List<FurnaceSlotPlan> plans, List<OreGroup> groups, boolean fueledOnly) {
        // 1) Claim any unassigned furnaces that ALREADY hold one of our ore groups (top up existing smelters first).
        for (FurnaceSlotPlan p : plans) {
            if (p.ownerGroup != null || (fueledOnly && !p.isFueled) || p.isInputEmpty()) {
                continue;
            }
            for (OreGroup g : groups) {
                if (g.remainingToPlace > 0 && p.inputMatches(g) && p.outputCompatible(g) && p.freeCapacity(g) > 0) {
                    p.ownerGroup = g;
                    g.assigned.add(p);
                    break;
                }
            }
        }

        // 2) Gather free empty furnaces for this pass (Blast Furnaces first, preserving spatial wall order).
        List<FurnaceSlotPlan> freeBlast = new ArrayList<>();
        List<FurnaceSlotPlan> freeRegular = new ArrayList<>();
        for (FurnaceSlotPlan p : plans) {
            if (p.ownerGroup == null && p.isInputEmpty() && (!fueledOnly || p.isFueled)) {
                if (p.isBlast) {
                    freeBlast.add(p);
                } else {
                    freeRegular.add(p);
                }
            }
        }

        // 3) First ensure every ore group with remaining items gets at least 1 compatible furnace if possible.
        for (OreGroup g : groups) {
            if (g.remainingToPlace <= 0) {
                continue;
            }
            if (hasAssignedCapacity(g)) {
                continue;
            }
            FurnaceSlotPlan picked = takeFirstCompatible(freeBlast, g);
            if (picked == null) {
                picked = takeFirstCompatible(freeRegular, g);
            }
            if (picked != null) {
                picked.ownerGroup = g;
                g.assigned.add(picked);
            }
        }

        // 4) Allocate remaining free furnaces by D'Hondt highest workload per speed unit (Blast Furnaces first).
        allocateFreePoolByWorkload(freeBlast, groups);
        allocateFreePoolByWorkload(freeRegular, groups);

        // 5) Water-fill each group's items across its assigned furnaces weighted by speedWeight (Blast = 2x, Furnace = 1x).
        for (OreGroup g : groups) {
            if (g.remainingToPlace > 0 && !g.assigned.isEmpty()) {
                distributeGroupSpeedWeighted(g);
            }
        }
    }

    private static boolean hasAssignedCapacity(OreGroup g) {
        for (FurnaceSlotPlan p : g.assigned) {
            if (p.freeCapacity(g) > 0) {
                return true;
            }
        }
        return false;
    }

    private static FurnaceSlotPlan takeFirstCompatible(List<FurnaceSlotPlan> pool, OreGroup g) {
        for (int i = 0; i < pool.size(); i++) {
            FurnaceSlotPlan p = pool.get(i);
            if (p.outputCompatible(g)) {
                pool.remove(i);
                return p;
            }
        }
        return null;
    }

    private static void allocateFreePoolByWorkload(List<FurnaceSlotPlan> pool, List<OreGroup> groups) {
        while (!pool.isEmpty()) {
            OreGroup bestGroup = null;
            double bestScore = -1.0;

            for (OreGroup g : groups) {
                if (g.remainingToPlace <= 0) {
                    continue;
                }
                // Don't assign more furnaces than items remaining!
                if (g.assigned.size() >= g.remainingToPlace + totalExisting(g)) {
                    continue;
                }
                if (!hasAnyCompatible(pool, g)) {
                    continue;
                }
                int speedSum = Math.max(1, g.assignedSpeedSum());
                double score = (double) g.remainingWorkload() / (double) speedSum;
                if (score > bestScore) {
                    bestScore = score;
                    bestGroup = g;
                }
            }

            if (bestGroup == null) {
                break;
            }
            FurnaceSlotPlan picked = takeFirstCompatible(pool, bestGroup);
            if (picked == null) {
                break;
            }
            picked.ownerGroup = bestGroup;
            bestGroup.assigned.add(picked);
        }
    }

    private static int totalExisting(OreGroup g) {
        int sum = 0;
        for (FurnaceSlotPlan p : g.assigned) {
            sum += p.existingCount + p.addedCount;
        }
        return sum;
    }

    private static boolean hasAnyCompatible(List<FurnaceSlotPlan> pool, OreGroup g) {
        for (FurnaceSlotPlan p : pool) {
            if (p.outputCompatible(g)) {
                return true;
            }
        }
        return false;
    }

    private static void distributeGroupSpeedWeighted(OreGroup g) {
        // Iteratively allocate remaining items to the furnace with the lowest current (load / speedWeight)
        // so all Blast (2x) and Regular (1x) furnaces finish at the exact same time!
        List<FurnaceSlotPlan> list = g.assigned;
        while (g.remainingToPlace > 0) {
            FurnaceSlotPlan best = null;
            double bestFinishTime = Double.MAX_VALUE;
            for (int i = 0; i < list.size(); i++) {
                FurnaceSlotPlan p = list.get(i);
                if (p.freeCapacity(g) <= 0) {
                    continue;
                }
                // Time after placing 1 more item into furnace p:
                double nextFinish = (double) (p.existingCount + p.addedCount + 1) / (double) p.speedWeight;
                if (nextFinish < bestFinishTime - 1e-9
                        || (Math.abs(nextFinish - bestFinishTime) <= 1e-9 && best != null && p.speedWeight > best.speedWeight)) {
                    bestFinishTime = nextFinish;
                    best = p;
                }
            }
            if (best == null) {
                break;
            }
            best.addedCount++;
            g.remainingToPlace--;
        }
    }

    private static OreGroup getOrCreateGroup(ServerLevel level, Map<ItemKey, OreGroup> map, ItemStack stack, boolean clickedType) {
        ItemKey key = ItemKey.of(stack);
        OreGroup existing = map.get(key);
        if (existing != null) {
            return existing;
        }
        SingleRecipeInput input = new SingleRecipeInput(stack.copyWithCount(1));
        Optional<RecipeHolder<BlastingRecipe>> holder = level.recipeAccess().getRecipeFor(RecipeType.BLASTING, input, level);
        if (holder.isEmpty()) {
            return null;
        }
        BlastingRecipe recipe = holder.get().value();
        ItemStack resultSample = recipe.assemble(input);
        OreGroup created = new OreGroup(key, stack, resultSample, recipe.cookingTime(), clickedType);
        map.put(key, created);
        return created;
    }
}
