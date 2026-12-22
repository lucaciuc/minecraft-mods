package com.treeminer;

import com.treeminer.FastSectionScanner.SectionCanopyLookup;
import com.treeminer.FastSectionScanner.SectionTrunkLookup;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Ultra-low-memory, zero-allocation tree-felling engine for Tree Miner.
 * <p>
 * Architecture highlights:
 * <ul>
 *   <li>L1-resident 41x73x41 trunk bit-tensor (~15.3 KB) with dynamic dirty-word reset + 8 KB initial
 *       dynamic bounding-box leaf distance grids (~42 KB total per thread, &gt;115x smaller than v1.0.0).</li>
 *   <li>Closed-Component Canopy Theorem: Phase 2 tracks adjacent foreign logs and boundary leaks,
 *       skipping Phase 3 chunk SWAR scanning completely (0 ns) on ~90%+ of all trees and restricting
 *       merged-canopy scans strictly to the leaked border.</li>
 *   <li>O(1) array trunk membership via {@code ourDistGrid[idx] == 0}, zero-copy tick-0 free blocks,
 *       reusable scan visitor, and packed primitive slice results.</li>
 *   <li>Original O(V + E) flat-grid Dial's root-cluster trunk separator ({@link TreeTrunkSeparator}) +
 *       Voronoi bisector pruning for exact canopy splitting.</li>
 *   <li>Direct chunk-write fast path preserving waterlogged blocks, exterior-only {@code flags = 3}
 *       neighbor cascading (vines, pale hanging moss, weeping vines, cocoa, snow), batched mob navigation,
 *       zero-entity drop/XP/replant pipeline (100% Fortune / Silk Touch / True Luck exact),
 *       Giant Red &amp; Brown Mushroom support, optional {@code TOP_DOWN} chop mode, and 192-blocks/tick streaming.</li>
 * </ul>
 */
public class TreeMiningLogic {
    private static final ThreadLocal<Boolean> IS_MINING = ThreadLocal.withInitial(() -> false);

    private static final int MAX_LEAF_DISTANCE = 6;
    private static final int MIN_TREE_LEAVES = 3;
    private static final int FULL_TREE_SCAN_CAP = TreeMinerConfig.MAX_LIMIT;
    private static final int MAX_MANGROVE_ROOTS = 96;
    private static final int MAX_DIST_GRID_VOLUME = 262_144;
    private static final int TWO_PHASE_BREAK_THRESHOLD = 6;
    private static final int NAV_BATCH_THRESHOLD = 8;
    private static final int MAX_INSTANT_BATCH_BLOCKS = 192;
    private static final int MAX_CANOPY_EFFECT_BURSTS = 4;
    private static final int MAX_TOP_DOWN_SESSIONS = 8;
    private static final long TOP_DOWN_SESSION_TTL_TICKS = 400L; // 20 seconds of inactivity

    private static final byte CAND_NATURAL_LEAF = 0;
    private static final byte CAND_AZALEA_LEAF = 1;
    private static final byte CAND_SHROOMLIGHT = 2;

    private static final Predicate<Block> PRED_IS_LOG = TreeSpeciesCache::isLog;
    private static final Predicate<Block> PRED_IS_MUSHROOM_STEM = TreeSpeciesCache::isMushroomStem;

    private static final TagKey<Item> TAG_C_AXES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "axes"));
    private static final TagKey<Item> TAG_FORGE_AXES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("forge", "axes"));
    private static final Map<Item, Boolean> VALID_AXE_CACHE = new IdentityHashMap<>();
    private static final Set<UUID> CUSTOM_KEY_ACTIVE_PLAYERS = ConcurrentHashMap.newKeySet();

    public static void setPlayerCustomKeyActive(UUID playerId, boolean active) {
        if (playerId == null) return;
        if (active) {
            CUSTOM_KEY_ACTIVE_PLAYERS.add(playerId);
        } else {
            CUSTOM_KEY_ACTIVE_PLAYERS.remove(playerId);
        }
    }

    public static void clearPlayerState(UUID playerId) {
        if (playerId != null) {
            CUSTOM_KEY_ACTIVE_PLAYERS.remove(playerId);
        }
    }

    public static boolean isActivationActive(Player player) {
        if (player == null) return false;
        if (CUSTOM_KEY_ACTIVE_PLAYERS.contains(player.getUUID())) {
            return true;
        }
        String mode = TreeMinerConfig.get().activationMode;
        if (TreeMinerConfig.ACTIVATION_ALWAYS.equals(mode)) {
            return true;
        }
        if (TreeMinerConfig.ACTIVATION_SNEAK_DISABLE.equals(mode)) {
            return !player.isShiftKeyDown();
        }
        return player.isShiftKeyDown();
    }

    public static boolean isValidAxe(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Item item = stack.getItem();
        Boolean cached = VALID_AXE_CACHE.get(item);
        if (cached != null) return cached;
        boolean valid = stack.is(ItemTags.AXES) || stack.is(TAG_C_AXES) || stack.is(TAG_FORGE_AXES);
        if (!valid) {
            String path = BuiltInRegistries.ITEM.getKey(item).getPath().toLowerCase(Locale.ROOT);
            valid = path.endsWith("_paxel")
                    || path.endsWith("_multitool")
                    || path.endsWith("_aiot")
                    || path.endsWith("_mattock")
                    || path.endsWith("_lumber_axe")
                    || path.endsWith("_battleaxe");
        }
        VALID_AXE_CACHE.put(item, valid);
        return valid;
    }

    private static ItemStack prepareLeafLootTool(ItemStack baseTool, boolean stripSilkTouch) {
        if (!stripSilkTouch || baseTool == null || baseTool.isEmpty()) {
            return baseTool;
        }
        var enchants = EnchantmentHelper.getEnchantmentsForCrafting(baseTool);
        if (enchants.isEmpty()) {
            return baseTool;
        }
        boolean hasSilk = false;
        for (var holder : enchants.keySet()) {
            if (holder.is(Enchantments.SILK_TOUCH)) {
                hasSilk = true;
                break;
            }
        }
        if (!hasSilk) {
            return baseTool;
        }
        ItemStack copy = baseTool.copy();
        EnchantmentHelper.updateEnchantments(copy, mutable -> mutable.removeIf(h -> h.is(Enchantments.SILK_TOUCH)));
        return copy;
    }

    private static final class TreeBatchState {
        ServerLevel xpCaptureLevel;
        long capturedXp;
        ServerLevel navSuppressLevel;
    }

    private static final ThreadLocal<TreeBatchState> BATCH_STATE = ThreadLocal.withInitial(TreeBatchState::new);
    private static volatile ServerLevel activeXpCaptureLevel = null;
    private static volatile ServerLevel activeNavSuppressLevel = null;

    public static boolean tryCaptureTreeXp(ServerLevel level, int amount) {
        if (activeXpCaptureLevel != level) return false;
        TreeBatchState batch = BATCH_STATE.get();
        if (batch.xpCaptureLevel != level) return false;
        if (amount > 0) batch.capturedXp += amount;
        return true;
    }

    public static boolean isSuppressingBlockUpdateNavigation(ServerLevel level) {
        if (activeNavSuppressLevel != level) return false;
        return BATCH_STATE.get().navSuppressLevel == level;
    }

    private static final class BlockMiningData {
        final boolean disabled;
        final int limit;
        final boolean isTrunk;
        final boolean isMineable;
        final boolean damagePerBlock;

        BlockMiningData(boolean disabled, int limit, boolean isTrunk, boolean damagePerBlock) {
            this.disabled = disabled;
            this.limit = limit;
            this.isTrunk = isTrunk;
            this.isMineable = isTrunk || limit != -1;
            this.damagePerBlock = damagePerBlock;
        }
    }

    private static BlockMiningData[] FAST_CONFIG_CACHE = new BlockMiningData[0];

    public static void invalidateConfigCache() {
        Arrays.fill(FAST_CONFIG_CACHE, null);
        clearTopDownSessions();
    }

    public static void invalidateAllCaches() {
        Arrays.fill(FAST_CONFIG_CACHE, null);
        VALID_AXE_CACHE.clear();
        clearTopDownSessions();
        TreeSpeciesCache.invalidate();
    }

    private static BlockMiningData getMiningData(Block block) {
        int id = BuiltInRegistries.BLOCK.getId(block);
        if (id < 0) return computeMiningData(block);
        BlockMiningData[] cache = FAST_CONFIG_CACHE;
        if (id >= cache.length) {
            int newSize = Math.max(BuiltInRegistries.BLOCK.size() + 128, id + 128);
            cache = Arrays.copyOf(cache, newSize);
            FAST_CONFIG_CACHE = cache;
        }
        BlockMiningData data = cache[id];
        if (data == null) {
            data = computeMiningData(block);
            cache[id] = data;
        }
        return data;
    }

    private static BlockMiningData computeMiningData(Block block) {
        TreeMinerConfig cfg = TreeMinerConfig.get();
        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
        boolean disabled = cfg.disabledBlocks.contains(blockId);
        int lim = cfg.blockLimits.getOrDefault(blockId, -1);
        boolean isTrunkVal = TreeSpeciesCache.isLogOrMushroomStem(block);
        boolean dmgPerBlock = cfg.isDamagePerBlockFor(blockId);
        return new BlockMiningData(disabled, lim, isTrunkVal, dmgPerBlock);
    }

    public static boolean isMineableBlock(Block block) {
        BlockMiningData data = getMiningData(block);
        return !data.disabled && data.isMineable;
    }

    public static boolean isTrunkBlockCached(Block block) {
        return getMiningData(block).isTrunk;
    }

    public static int getEffectiveBlockLimit(Block block) {
        BlockMiningData data = getMiningData(block);
        int raw = data.limit != -1 ? data.limit : TreeMinerConfig.get().maxTreeSize;
        return TreeMinerConfig.clampLimit(raw);
    }

    // L1-resident 41x73x41 trunk visited bit-tensor (~15.3 KB — covers every vanilla tree incl. 32-tall Mega Jungles!)
    private static final int TENSOR_XZ_RADIUS = 20;
    private static final int TENSOR_Y_RADIUS = 36;
    private static final int TENSOR_XZ_DIM = TENSOR_XZ_RADIUS * 2 + 1;   // 41
    private static final int TENSOR_Y_DIM = TENSOR_Y_RADIUS * 2 + 1;     // 73
    private static final int TENSOR_AREA = TENSOR_XZ_DIM * TENSOR_Y_DIM; // 2993
    private static final int TENSOR_VOLUME = TENSOR_AREA * TENSOR_XZ_DIM;// 122713
    private static final int TENSOR_WORDS = (TENSOR_VOLUME >> 6) + 1;    // 1918 (~15.3 KB)
    private static final int TENSOR_CENTER_INDEX =
            TENSOR_XZ_RADIUS + TENSOR_Y_RADIUS * TENSOR_XZ_DIM + TENSOR_XZ_RADIUS * TENSOR_AREA;

    private static final int[] OFFSET_X = new int[35];
    private static final int[] OFFSET_Y = new int[35];
    private static final int[] OFFSET_Z = new int[35];
    private static final int[] OFFSET_TENSOR = new int[35];

    private static final int[] OFFSET_X_26 = new int[26];
    private static final int[] OFFSET_Y_26 = new int[26];
    private static final int[] OFFSET_Z_26 = new int[26];
    private static final int[] OFFSET_TENSOR_26 = new int[26];

    private static final int[] OFFSET_X_6 = {0, 0, 0, 0, -1, 1};
    private static final int[] OFFSET_Y_6 = {-1, 1, 0, 0, 0, 0};
    private static final int[] OFFSET_Z_6 = {0, 0, -1, 1, 0, 0};
    private static final Direction[] CARDINAL_DIRS = Direction.values();

    static {
        int idx = 0;
        int idx26 = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    int tOff = dx + dy * TENSOR_XZ_DIM + dz * TENSOR_AREA;
                    OFFSET_X[idx] = dx;
                    OFFSET_Y[idx] = dy;
                    OFFSET_Z[idx] = dz;
                    OFFSET_TENSOR[idx] = tOff;
                    idx++;

                    if (dy <= 1) {
                        OFFSET_X_26[idx26] = dx;
                        OFFSET_Y_26[idx26] = dy;
                        OFFSET_Z_26[idx26] = dz;
                        OFFSET_TENSOR_26[idx26] = tOff;
                        idx26++;
                    }
                }
            }
        }
    }

    /** Zero-allocation reusable Phase-3 SWAR visitor (avoids allocating a capturing lambda per chunk section). */
    private static final class ForeignScanVisitor implements FastSectionScanner.PosVisitor {
        int baseX, baseY, baseZ;
        int ourMinX, ourMaxX, ourMinY, ourMaxY, ourMinZ, ourMaxZ;
        int ourSX, ourArea;
        boolean ourUseGrid;
        byte[] ourDistGrid;
        Long2IntOpenHashMap ourDistFallback;
        LongArrayList foreignLogsList;
        LongOpenHashSet foreignDedup;

        @Override
        public void accept(int lx, int ly, int lz) {
            int wx = baseX + lx;
            int wy = baseY + ly;
            int wz = baseZ + lz;
            // O(1) trunk membership via ourDistGrid[idx] == 0 (eliminates ourLogsSet HashSet completely!)
            if (wx >= ourMinX && wx <= ourMaxX && wy >= ourMinY && wy <= ourMaxY && wz >= ourMinZ && wz <= ourMaxZ) {
                if (ourUseGrid) {
                    if (ourDistGrid[(wx - ourMinX) + (wy - ourMinY) * ourSX + (wz - ourMinZ) * ourArea] == 0) {
                        return;
                    }
                } else {
                    if (ourDistFallback.get(BlockPos.asLong(wx, wy, wz)) == 0) {
                        return;
                    }
                }
            }
            long packed = BlockPos.asLong(wx, wy, wz);
            if (foreignDedup.add(packed)) {
                foreignLogsList.add(packed);
            }
        }
    }

    /** Ultra-compact per-thread scratch state (~42 KB baseline instead of ~5,000 KB in v1.0.0). */
    private static final class ThreadScratch {
        final long[] visitedTensor = new long[TENSOR_WORDS]; // 15.3 KB (L1d resident)
        int[] dirtyWords = new int[512];                     // 2 KB (grows dynamically only if needed)
        final SectionTrunkLookup trunkLookup = new SectionTrunkLookup();
        final SectionCanopyLookup canopyLookup = new SectionCanopyLookup();
        final ForeignScanVisitor foreignScanVisitor = new ForeignScanVisitor();

        long[] logQueue = new long[256];
        long[] extraRoots = new long[MAX_MANGROVE_ROOTS];
        long[] leavesToBreak = new long[512];
        long[] leafQueue = new long[1024];

        // Dynamic L1/L2 leaf distance grids (start at 8 KB, grow up to 256 KB only on mega-trees)
        byte[] ourDistGrid = new byte[8192];
        int[] ourDistReset = new int[1024];
        byte[] foreignDistGrid = new byte[8192];
        int[] foreignDistReset = new int[1024];

        // Parallel candidate leaf arrays
        long[] candCoords = new long[512];
        int[] candGridIdx = new int[512];
        byte[] candKind = new byte[512];

        // Phase 2 output stats & canopy burst scratch (0 per-chop array allocations)
        final int[] ourPhaseOut = new int[16];
        final long[] canopyBurstPos = new long[MAX_CANOPY_EFFECT_BURSTS];
        final int[] canopyBurstStateId = new int[MAX_CANOPY_EFFECT_BURSTS];
        final long[] singleLogBuf = new long[1];
        final long[] lowerLogsBuf = new long[64];

        final LongArrayList foreignLogsList = new LongArrayList(64);
        final LongOpenHashSet foreignLogsDedup = new LongOpenHashSet(64);
        final LongOpenHashSet minedSet = new LongOpenHashSet(128);
        final LongOpenHashSet exteriorNotified = new LongOpenHashSet(128);
        final ArrayList<ItemStack> pendingDrops = new ArrayList<>(24);
        final Reference2IntOpenHashMap<Block> extraStats = new Reference2IntOpenHashMap<>(8);
        final BlockPos.MutableBlockPos mutA = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos mutB = new BlockPos.MutableBlockPos();

        ThreadScratch() {
            Arrays.fill(ourDistGrid, (byte) -1);
            Arrays.fill(foreignDistGrid, (byte) -1);
        }

        int[] ensureDirtyWords(int minCap) {
            if (dirtyWords.length < minCap) {
                dirtyWords = Arrays.copyOf(dirtyWords, Math.min(TENSOR_WORDS, Math.max(minCap, dirtyWords.length * 2)));
            }
            return dirtyWords;
        }

        long[] ensureLogQueue(int minCap) {
            if (logQueue.length < minCap) {
                logQueue = Arrays.copyOf(logQueue, Math.max(minCap, logQueue.length * 2));
            }
            return logQueue;
        }

        long[] ensureLeafQueue(int minCap) {
            if (leafQueue.length < minCap) {
                leafQueue = Arrays.copyOf(leafQueue, Math.max(minCap, leafQueue.length * 2));
            }
            return leafQueue;
        }

        long[] ensureLeavesToBreak(int minCap) {
            if (leavesToBreak.length < minCap) {
                leavesToBreak = Arrays.copyOf(leavesToBreak, Math.max(minCap, leavesToBreak.length * 2));
            }
            return leavesToBreak;
        }

        void ensureCandidateCapacity(int minCap) {
            if (candCoords.length < minCap) {
                int cap = Math.max(minCap, candCoords.length * 2);
                candCoords = Arrays.copyOf(candCoords, cap);
                candGridIdx = Arrays.copyOf(candGridIdx, cap);
                candKind = Arrays.copyOf(candKind, cap);
            }
        }

        byte[] ensureOurDistGrid(int vol) {
            if (ourDistGrid.length < vol) {
                int oldLen = ourDistGrid.length;
                ourDistGrid = Arrays.copyOf(ourDistGrid, vol);
                Arrays.fill(ourDistGrid, oldLen, vol, (byte) -1);
            }
            return ourDistGrid;
        }

        int[] ensureOurDistReset(int minCap) {
            if (ourDistReset.length < minCap) {
                ourDistReset = Arrays.copyOf(ourDistReset, Math.max(minCap, ourDistReset.length * 2));
            }
            return ourDistReset;
        }

        byte[] ensureForeignDistGrid(int vol) {
            if (foreignDistGrid.length < vol) {
                int oldLen = foreignDistGrid.length;
                foreignDistGrid = Arrays.copyOf(foreignDistGrid, vol);
                Arrays.fill(foreignDistGrid, oldLen, vol, (byte) -1);
            }
            return foreignDistGrid;
        }

        int[] ensureForeignDistReset(int minCap) {
            if (foreignDistReset.length < minCap) {
                foreignDistReset = Arrays.copyOf(foreignDistReset, Math.max(minCap, foreignDistReset.length * 2));
            }
            return foreignDistReset;
        }
    }

    private static final ThreadLocal<ThreadScratch> SCRATCH = ThreadLocal.withInitial(ThreadScratch::new);

    private static final class StreamedTreeJob {
        final ServerLevel level;
        final ServerPlayer player;
        final Block primaryBlock;
        final int speciesId;
        final boolean isTrunk;
        final boolean damagePerBlock;
        final boolean preferAzaleaReplant;
        final boolean shouldReplant;
        final boolean hitLimit;
        final int fullTreeLogCount;
        final int maxBlocksLimit;
        final long[] replantPositions;
        /** Frozen snapshot of the axe used on tick 0 so 0-durability canopy drops preserve Fortune/Silk Touch even on hotbar swap. */
        final ItemStack canopyToolSnapshot;
        final long[] logBlocks;
        final int logCount;
        final long[] freeBlocks;
        final int freeCount;
        int logCursor;
        int freeCursor;
        boolean allLogsBroken = true;
        int totalLogsBroken = 0;

        StreamedTreeJob(
                ServerLevel level, ServerPlayer player, Block primaryBlock, int speciesId,
                boolean isTrunk, boolean damagePerBlock, boolean preferAzaleaReplant,
                boolean shouldReplant, boolean hitLimit, int fullTreeLogCount, int maxBlocksLimit,
                long[] replantPositions, ItemStack canopyToolSnapshot,
                long[] logBlocks, int logCount, int initialLogCursor, int initialLogsBroken,
                long[] freeBlocks, int freeCount, int initialFreeCursor
        ) {
            this.level = level;
            this.player = player;
            this.primaryBlock = primaryBlock;
            this.speciesId = speciesId;
            this.isTrunk = isTrunk;
            this.damagePerBlock = damagePerBlock;
            this.preferAzaleaReplant = preferAzaleaReplant;
            this.shouldReplant = shouldReplant;
            this.hitLimit = hitLimit;
            this.fullTreeLogCount = fullTreeLogCount;
            this.maxBlocksLimit = maxBlocksLimit;
            this.replantPositions = replantPositions;
            this.canopyToolSnapshot = canopyToolSnapshot;
            this.logBlocks = logBlocks;
            this.logCount = logCount;
            this.logCursor = initialLogCursor;
            this.totalLogsBroken = initialLogsBroken;
            this.freeBlocks = freeBlocks;
            this.freeCount = freeCount;
            this.freeCursor = initialFreeCursor;
        }
    }

    /**
     * Bounded active tree session for {@code TOP_DOWN} mode. Preserves verified trunk membership,
     * descending-Y owned canopy, Mangrove roots, and exact 1x1 / 2x2 replant footprint across chops
     * so tall trees and Giant Mushrooms never abort mid-trunk and always auto-replant on the final log.
     */
    private static final class TopDownTreeSession {
        final ServerLevel level;
        final Block targetBlock;
        final Block bridgeBlock;
        final int speciesId;
        final boolean shouldReplant;
        final boolean preferAzaleaReplant;
        final long[] replantPositions;
        final long[] remainingLogs;
        final LongOpenHashSet remainingLogSet;
        final long[] pendingCanopy; // sorted descending by Y for smooth top-down peeling
        final long[] pendingRoots;
        int remainingLogCount;
        int canopyCursor;
        boolean chargedSingleDurability;
        long lastActiveTick;

        TopDownTreeSession(
                ServerLevel level, Block targetBlock, Block bridgeBlock, int speciesId,
                boolean shouldReplant, boolean preferAzaleaReplant, long[] replantPositions,
                long[] remainingLogs, int remainingLogCount,
                long[] pendingCanopy, long[] pendingRoots, long nowTick
        ) {
            this.level = level;
            this.targetBlock = targetBlock;
            this.bridgeBlock = bridgeBlock;
            this.speciesId = speciesId;
            this.shouldReplant = shouldReplant;
            this.preferAzaleaReplant = preferAzaleaReplant;
            this.replantPositions = replantPositions;
            this.remainingLogs = remainingLogs;
            this.remainingLogCount = remainingLogCount;
            this.remainingLogSet = new LongOpenHashSet(Math.max(16, remainingLogCount));
            for (int i = 0; i < remainingLogCount; i++) {
                this.remainingLogSet.add(remainingLogs[i]);
            }
            this.pendingCanopy = pendingCanopy;
            this.pendingRoots = pendingRoots;
            this.lastActiveTick = nowTick;
        }

        boolean matchesTrunkBlock(Block block) {
            return block == this.targetBlock || (this.bridgeBlock != null && block == this.bridgeBlock);
        }
    }

    private static final Queue<StreamedTreeJob> activeStreamJobs = new ArrayDeque<>();
    private static final TopDownTreeSession[] topDownSessions = new TopDownTreeSession[MAX_TOP_DOWN_SESSIONS];

    private static void clearTopDownSessions() {
        Arrays.fill(topDownSessions, null);
    }

    public static void clearActiveJobs() {
        activeStreamJobs.clear();
        CUSTOM_KEY_ACTIVE_PLAYERS.clear();
        clearTopDownSessions();
    }

    public static void tickBatchJobs() {
        if (activeStreamJobs.isEmpty()) return;
        long deadlineNs = System.nanoTime() + (long) TreeMinerConfig.get().maxTickMillis * 1_000_000L;
        int count = activeStreamJobs.size();
        for (int i = 0; i < count; i++) {
            if (i > 0 && System.nanoTime() >= deadlineNs) {
                break;
            }
            StreamedTreeJob job = activeStreamJobs.poll();
            if (job == null) continue;
            if (job.player.hasDisconnected() || !job.player.isAlive() || job.player.level() != job.level) {
                continue;
            }

            int budget = MAX_INSTANT_BATCH_BLOCKS;
            int logFrom = job.logCursor;
            int logTo = Math.min(job.logCount, logFrom + budget);
            budget -= (logTo - logFrom);

            int freeFrom = job.freeCursor;
            int freeTo = (logTo >= job.logCount && job.allLogsBroken && budget > 0)
                    ? Math.min(job.freeCount, freeFrom + budget)
                    : freeFrom;

            boolean isFinalBatch = (logTo >= job.logCount && freeTo >= job.freeCount);
            IS_MINING.set(true);
            try {
                int packed = executeTreeSlice(
                        job.level, job.player, job.primaryBlock, job.speciesId,
                        job.isTrunk, job.damagePerBlock, false, false,
                        job.canopyToolSnapshot,
                        job.logBlocks, logFrom, logTo,
                        job.freeBlocks, freeFrom, freeTo,
                        isFinalBatch && job.shouldReplant && job.allLogsBroken,
                        job.preferAzaleaReplant, job.replantPositions
                );
                job.totalLogsBroken += (packed >>> 1);
                if ((packed & 1) != 0) {
                    job.allLogsBroken = false;
                }
                job.logCursor = logTo;
                job.freeCursor = freeTo;
            } finally {
                IS_MINING.set(false);
            }

            if (job.allLogsBroken && (job.logCursor < job.logCount || job.freeCursor < job.freeCount)) {
                activeStreamJobs.offer(job);
            } else if (job.hitLimit && job.totalLogsBroken > 0) {
                job.player.sendOverlayMessage(Component.literal("§eTree Miner: Felled " + job.totalLogsBroken + "/" + job.fullTreeLogCount
                        + " logs (limit: " + job.maxBlocksLimit + "). Raise block limit for giant trees."));
            }
        }
    }

    public static boolean onBlockBreak(Level world, Player player, BlockPos pos, BlockState state, BlockEntity blockEntity) {
        if (IS_MINING.get()) return true;

        if (!world.isClientSide() && isActivationActive(player) && isValidAxe(player.getMainHandItem()) && player instanceof ServerPlayer serverPlayer) {
            Block block = state.getBlock();
            BlockMiningData data = getMiningData(block);

            if (data.disabled || !data.isMineable) {
                return true;
            }

            TreeMinerConfig cfg = TreeMinerConfig.get();
            int rawLimit = data.limit != -1 ? data.limit : cfg.maxTreeSize;
            int limit = TreeMinerConfig.clampLimit(rawLimit);

            ItemStack mainHand = player.getMainHandItem();
            if (!player.isCreative() && mainHand.isDamageableItem() && cfg.preventToolBreak) {
                int reserve = cfg.effectiveDurabilityReserve(mainHand.getMaxDamage());
                if (mainHand.getDamageValue() >= mainHand.getMaxDamage() - reserve) {
                    serverPlayer.sendOverlayMessage(Component.literal("§cSafety Net: Your axe reached its durability reserve (" + reserve + ")!"));
                    return false;
                }
            }

            mineTree((ServerLevel) world, serverPlayer, pos, block, limit, data.isTrunk, data.damagePerBlock);
            return false;
        }
        return true;
    }

    private static void mineTree(
            ServerLevel world,
            ServerPlayer player,
            BlockPos startPos,
            Block targetBlock,
            int maxBlocks,
            boolean isTrunk,
            boolean damagePerBlock
    ) {
        IS_MINING.set(true);
        TreeMinerConfig cfg = TreeMinerConfig.get();
        ThreadScratch s = SCRATCH.get();
        boolean isMushroomTrunk = isTrunk && TreeSpeciesCache.isMushroomStem(targetBlock);
        int speciesId = (isTrunk && !isMushroomTrunk) ? TreeSpeciesCache.speciesIdOf(targetBlock) : TreeSpeciesCache.SPECIES_NONE;

        int dirtyCount = 0;
        boolean ourUseGrid = false;
        int ourGridVol = 0;
        int ourResetCount = 0;
        boolean foreignUseGrid = false;
        int foreignGridVol = 0;
        int foreignResetCount = 0;

        try {
            long startLong = startPos.asLong();

            // Active TOP_DOWN session fast path: skips all 7 scan phases (~1 us) and keeps tall trees &
            // Giant Mushrooms felling smoothly even after the upper canopy has already been peeled off!
            if (isTrunk && cfg.isTopDownMode()) {
                int sessionSlot = findActiveTopDownSession(world, targetBlock, startLong);
                if (sessionSlot != -1) {
                    executeTopDownStep(sessionSlot, world, player, startLong, damagePerBlock);
                    return;
                }
            }

            // =========================================================================
            // PHASE 1: L1-Resident 41x73x41 Bit-Tensor Trunk BFS
            // =========================================================================
            final int scanLimit = isTrunk ? Math.max(maxBlocks, FULL_TREE_SCAN_CAP) : maxBlocks;
            long[] logQueue = s.ensureLogQueue(Math.min(scanLimit, Math.max(256, maxBlocks)));
            long[] visitedTensor = s.visitedTensor;
            int[] dirtyWords = s.dirtyWords;
            boolean useTensor = true;
            LongOpenHashSet visitedOverflow = null;

            Block bridgeBlock = (speciesId == TreeSpeciesCache.SPECIES_PALE_OAK)
                    ? TreeSpeciesCache.getCreakingHeartBlock()
                    : null;
            SectionTrunkLookup trunkLookup = s.trunkLookup;
            trunkLookup.begin(world, targetBlock, bridgeBlock);

            int head = 0;
            int tail = 0;
            int startX = startPos.getX();
            int startY = startPos.getY();
            int startZ = startPos.getZ();
            logQueue[tail++] = startLong;

            int centerWord = TENSOR_CENTER_INDEX >> 6;
            visitedTensor[centerWord] = 1L << TENSOR_CENTER_INDEX;
            dirtyWords[dirtyCount++] = centerWord;

            final int[] oxArr = isTrunk ? OFFSET_X : OFFSET_X_26;
            final int[] oyArr = isTrunk ? OFFSET_Y : OFFSET_Y_26;
            final int[] ozArr = isTrunk ? OFFSET_Z : OFFSET_Z_26;
            final int[] otArr = isTrunk ? OFFSET_TENSOR : OFFSET_TENSOR_26;
            final int dirCount = oxArr.length;
            final int maxLocalY = isTrunk ? 13 : 14;
            final boolean cutAboveOnly = isTrunk && cfg.cutAboveOnly;

            try {
                while (head < tail && tail < scanLimit) {
                    long current = logQueue[head++];
                    int cx = BlockPos.getX(current);
                    int cy = BlockPos.getY(current);
                    int cz = BlockPos.getZ(current);

                    int baseDx = cx - startX + TENSOR_XZ_RADIUS;
                    int baseDy = cy - startY + TENSOR_Y_RADIUS;
                    int baseDz = cz - startZ + TENSOR_XZ_RADIUS;

                    if (useTensor
                            && baseDx > 0 && baseDx < TENSOR_XZ_DIM - 1
                            && baseDy > 0 && baseDy < TENSOR_Y_DIM - 2
                            && baseDz > 0 && baseDz < TENSOR_XZ_DIM - 1) {
                        int baseIndex = baseDx + baseDy * TENSOR_XZ_DIM + baseDz * TENSOR_AREA;
                        int lx = cx & 15;
                        int ly = cy & 15;
                        int lz = cz & 15;

                        if (lx >= 1 && lx <= 14 && ly >= 1 && ly <= maxLocalY && lz >= 1 && lz <= 14) {
                            SectionTrunkLookup.CachedSection slot = trunkLookup.resolveSlot(cx, cy, cz);
                            if (slot == null || !slot.hasTarget()) continue;
                            for (int i = 0; i < dirCount; i++) {
                                int oy = oyArr[i];
                                if (cutAboveOnly && cy + oy < startY) continue;
                                int tIdx = baseIndex + otArr[i];
                                int word = tIdx >> 6;
                                long mask = 1L << tIdx;
                                long prev = visitedTensor[word];
                                if ((prev & mask) == 0L) {
                                    if (prev == 0L) {
                                        if (dirtyCount >= dirtyWords.length) dirtyWords = s.ensureDirtyWords(dirtyCount + 1);
                                        dirtyWords[dirtyCount++] = word;
                                    }
                                    visitedTensor[word] = prev | mask;
                                    int ox = oxArr[i], oz = ozArr[i];
                                    if (slot.isLocalTarget(trunkLookup, lx + ox, ly + oy, lz + oz)) {
                                        if (tail >= logQueue.length) {
                                            logQueue = s.ensureLogQueue(Math.min(scanLimit, Math.max(logQueue.length * 2, tail + 64)));
                                        }
                                        logQueue[tail++] = BlockPos.asLong(cx + ox, cy + oy, cz + oz);
                                        if (tail >= scanLimit) break;
                                    }
                                }
                            }
                            continue;
                        }

                        for (int i = 0; i < dirCount; i++) {
                            int ny = cy + oyArr[i];
                            if (cutAboveOnly && ny < startY) continue;
                            int tIdx = baseIndex + otArr[i];
                            int word = tIdx >> 6;
                            long mask = 1L << tIdx;
                            long prev = visitedTensor[word];
                            if ((prev & mask) == 0L) {
                                if (prev == 0L) {
                                    if (dirtyCount >= dirtyWords.length) dirtyWords = s.ensureDirtyWords(dirtyCount + 1);
                                    dirtyWords[dirtyCount++] = word;
                                }
                                visitedTensor[word] = prev | mask;
                                int nx = cx + oxArr[i], nz = cz + ozArr[i];
                                if (trunkLookup.isTarget(nx, ny, nz)) {
                                    if (tail >= logQueue.length) {
                                        logQueue = s.ensureLogQueue(Math.min(scanLimit, Math.max(logQueue.length * 2, tail + 64)));
                                    }
                                    logQueue[tail++] = BlockPos.asLong(nx, ny, nz);
                                    if (tail >= scanLimit) break;
                                }
                            }
                        }
                        continue;
                    }

                    int baseIndex = baseDx + baseDy * TENSOR_XZ_DIM + baseDz * TENSOR_AREA;
                    for (int i = 0; i < dirCount; i++) {
                        int nx = cx + oxArr[i];
                        int ny = cy + oyArr[i];
                        int nz = cz + ozArr[i];
                        if (cutAboveOnly && ny < startY) continue;

                        if (useTensor) {
                            int ndx = baseDx + oxArr[i];
                            int ndy = baseDy + oyArr[i];
                            int ndz = baseDz + ozArr[i];
                            if (ndx < 0 || ndx >= TENSOR_XZ_DIM || ndy < 0 || ndy >= TENSOR_Y_DIM || ndz < 0 || ndz >= TENSOR_XZ_DIM) {
                                visitedOverflow = new LongOpenHashSet(Math.max(dirtyCount * 16, 256));
                                for (int d = 0; d < dirtyCount; d++) {
                                    int w = dirtyWords[d];
                                    long bits = visitedTensor[w];
                                    visitedTensor[w] = 0L;
                                    int baseBit = w << 6;
                                    while (bits != 0L) {
                                        int bitIdx = baseBit | Long.numberOfTrailingZeros(bits);
                                        bits &= (bits - 1L);
                                        int rz = bitIdx / TENSOR_AREA;
                                        int rem = bitIdx - rz * TENSOR_AREA;
                                        int ry = rem / TENSOR_XZ_DIM;
                                        int rx = rem - ry * TENSOR_XZ_DIM;
                                        visitedOverflow.add(BlockPos.asLong(
                                                startX + rx - TENSOR_XZ_RADIUS,
                                                startY + ry - TENSOR_Y_RADIUS,
                                                startZ + rz - TENSOR_XZ_RADIUS
                                        ));
                                    }
                                }
                                dirtyCount = 0;
                                useTensor = false;
                            }
                        }

                        boolean unvisited;
                        if (useTensor) {
                            int tIdx = baseIndex + otArr[i];
                            int word = tIdx >> 6;
                            long mask = 1L << tIdx;
                            long prev = visitedTensor[word];
                            unvisited = (prev & mask) == 0L;
                            if (unvisited) {
                                if (prev == 0L) {
                                    if (dirtyCount >= dirtyWords.length) dirtyWords = s.ensureDirtyWords(dirtyCount + 1);
                                    dirtyWords[dirtyCount++] = word;
                                }
                                visitedTensor[word] = prev | mask;
                            }
                        } else {
                            unvisited = visitedOverflow.add(BlockPos.asLong(nx, ny, nz));
                        }

                        if (unvisited && trunkLookup.isTarget(nx, ny, nz)) {
                            if (tail >= logQueue.length) {
                                logQueue = s.ensureLogQueue(Math.min(scanLimit, Math.max(logQueue.length * 2, tail + 64)));
                            }
                            logQueue[tail++] = BlockPos.asLong(nx, ny, nz);
                            if (tail >= scanLimit) break;
                        }
                    }
                }
            } finally {
                trunkLookup.end();
                for (int i = 0; i < dirtyCount; i++) {
                    visitedTensor[dirtyWords[i]] = 0L;
                }
                dirtyCount = 0;
            }

            // Resolve Red vs Brown Huge Mushroom species from the cap sitting above the stem
            if (isMushroomTrunk) {
                speciesId = TreeSpeciesCache.resolveMushroomSpecies(world, logQueue, tail);
                if (speciesId == TreeSpeciesCache.SPECIES_NONE) {
                    player.gameMode.destroyBlock(startPos);
                    return;
                }
            }

            // =========================================================================
            // PHASE 1.5: O(V + E) Flat-Grid Dial's Root-Cluster Trunk Separation
            // =========================================================================
            LongArrayList foreignLogsList = s.foreignLogsList;
            LongOpenHashSet foreignDedup = s.foreignLogsDedup;
            foreignLogsList.clear();
            foreignDedup.clear();
            if (isTrunk && cfg.separateTouchingTrees && tail >= 4) {
                tail = TreeTrunkSeparator.separate(world, logQueue, tail, speciesId, foreignLogsList);
                for (int i = 0; i < foreignLogsList.size(); i++) {
                    foreignDedup.add(foreignLogsList.getLong(i));
                }
            }

            int tightMinX = startX, tightMaxX = startX;
            int tightMinY = startY, tightMaxY = startY;
            int tightMinZ = startZ, tightMaxZ = startZ;
            for (int i = 0; i < tail; i++) {
                long p = logQueue[i];
                int px = BlockPos.getX(p), py = BlockPos.getY(p), pz = BlockPos.getZ(p);
                tightMinX = Math.min(tightMinX, px);
                tightMaxX = Math.max(tightMaxX, px);
                tightMinY = Math.min(tightMinY, py);
                tightMaxY = Math.max(tightMaxY, py);
                tightMinZ = Math.min(tightMinZ, pz);
                tightMaxZ = Math.max(tightMaxZ, pz);
            }

            int leavesFoundCount = 0;
            int ownedNaturalLeafCount = 0;
            int azaleaLeafCount = 0;
            int extraRootsCount = 0;

            if (isTrunk) {
                // =========================================================================
                // PHASE 2: Closed-Component Canopy BFS (instant anti-house abort + skips Phase 3 on ~90%+ trees!)
                // =========================================================================
                int leafMinX = tightMinX - MAX_LEAF_DISTANCE;
                int leafMaxX = tightMaxX + MAX_LEAF_DISTANCE;
                int leafMinY = Math.max(world.getMinY(), tightMinY - MAX_LEAF_DISTANCE);
                int leafMaxY = Math.min(world.getMaxY() - 1, tightMaxY + MAX_LEAF_DISTANCE);
                int leafMinZ = tightMinZ - MAX_LEAF_DISTANCE;
                int leafMaxZ = tightMaxZ + MAX_LEAF_DISTANCE;

                int ourSX = leafMaxX - leafMinX + 1;
                int ourSY = leafMaxY - leafMinY + 1;
                int ourSZ = leafMaxZ - leafMinZ + 1;
                int ourArea = ourSX * ourSY;
                long ourVolLong = (long) ourArea * ourSZ;
                ourUseGrid = ourVolLong > 0L && ourVolLong <= MAX_DIST_GRID_VOLUME;
                ourGridVol = ourUseGrid ? (int) ourVolLong : 0;

                byte[] ourDistGrid = ourUseGrid ? s.ensureOurDistGrid(ourGridVol) : null;
                Long2IntOpenHashMap ourDistFallback = ourUseGrid ? null : new Long2IntOpenHashMap(512);
                if (ourDistFallback != null) ourDistFallback.defaultReturnValue(-1);

                int effectiveLeafSpecies = speciesId;
                int[] ourPhaseOut = s.ourPhaseOut;

                runOurCanopyBfs(
                        world, s, logQueue, tail, effectiveLeafSpecies,
                        leafMinX, leafMaxX, leafMinY, leafMaxY, leafMinZ, leafMaxZ,
                        ourSX, ourArea, ourUseGrid, ourDistGrid, ourDistFallback,
                        foreignLogsList, foreignDedup, ourPhaseOut
                );
                ourResetCount = ourPhaseOut[0];

                // Jungle Bush Edge Case: 1-2 jungle_log trunks topped with oak_leaves!
                if (speciesId == TreeSpeciesCache.SPECIES_JUNGLE && ourPhaseOut[2] == 0 && tail <= 2) {
                    resetDistGrid(ourUseGrid, ourDistGrid, ourGridVol, s.ourDistReset, ourResetCount, ourDistFallback);
                    ourResetCount = 0;
                    foreignLogsList.clear();
                    foreignDedup.clear();
                    effectiveLeafSpecies = TreeSpeciesCache.SPECIES_OAK;
                    runOurCanopyBfs(
                            world, s, logQueue, tail, effectiveLeafSpecies,
                            leafMinX, leafMaxX, leafMinY, leafMaxY, leafMinZ, leafMaxZ,
                            ourSX, ourArea, ourUseGrid, ourDistGrid, ourDistFallback,
                            foreignLogsList, foreignDedup, ourPhaseOut
                    );
                    ourResetCount = ourPhaseOut[0];
                }

                int candCount = ourPhaseOut[1];
                int rawNaturalCount = ourPhaseOut[2];

                // Instant Anti-House Short-Circuit: houses/builds abort HERE with 0 foreign scans & 0 foreign BFS!
                if (rawNaturalCount < MIN_TREE_LEAVES) {
                    player.gameMode.destroyBlock(startPos);
                    return;
                }

                // =========================================================================
                // PHASE 3: Closed-Component SWAR Foreign Log Scan
                //   - frontierLeaked == 0 (~90%+ of all trees): SKIPPED COMPLETELY (0 ns)!
                //   - frontierLeaked == 1 (merged mega-canopy): scans ONLY [leakMin-6 .. leakMax+6]!
                // =========================================================================
                int ourLeafMinX = ourPhaseOut[3], ourLeafMaxX = ourPhaseOut[4];
                int ourLeafMinY = ourPhaseOut[5], ourLeafMaxY = ourPhaseOut[6];
                int ourLeafMinZ = ourPhaseOut[7], ourLeafMaxZ = ourPhaseOut[8];
                boolean frontierLeaked = (ourPhaseOut[9] != 0);

                if (frontierLeaked) {
                    int scanMinX = ourPhaseOut[10] - MAX_LEAF_DISTANCE;
                    int scanMaxX = ourPhaseOut[11] + MAX_LEAF_DISTANCE;
                    int scanMinY = Math.max(world.getMinY(), ourPhaseOut[12] - MAX_LEAF_DISTANCE);
                    int scanMaxY = Math.min(world.getMaxY() - 1, ourPhaseOut[13] + MAX_LEAF_DISTANCE);
                    int scanMinZ = ourPhaseOut[14] - MAX_LEAF_DISTANCE;
                    int scanMaxZ = ourPhaseOut[15] + MAX_LEAF_DISTANCE;

                    ForeignScanVisitor visitor = s.foreignScanVisitor;
                    visitor.ourMinX = leafMinX; visitor.ourMaxX = leafMaxX;
                    visitor.ourMinY = leafMinY; visitor.ourMaxY = leafMaxY;
                    visitor.ourMinZ = leafMinZ; visitor.ourMaxZ = leafMaxZ;
                    visitor.ourSX = ourSX;
                    visitor.ourArea = ourArea;
                    visitor.ourUseGrid = ourUseGrid;
                    visitor.ourDistGrid = ourDistGrid;
                    visitor.ourDistFallback = ourDistFallback;
                    visitor.foreignLogsList = foreignLogsList;
                    visitor.foreignDedup = foreignDedup;

                    Predicate<Block> foreignMatcher = isMushroomTrunk ? PRED_IS_MUSHROOM_STEM : PRED_IS_LOG;
                    int minWorldY = world.getMinY();
                    int minSecY = world.getMinSectionY();

                    for (int cx = scanMinX >> 4; cx <= scanMaxX >> 4; cx++) {
                        int chunkBlockX = cx << 4;
                        int xFrom = Math.max(scanMinX, chunkBlockX) & 15;
                        int xTo = Math.min(scanMaxX, chunkBlockX + 15) & 15;

                        for (int cz = scanMinZ >> 4; cz <= scanMaxZ >> 4; cz++) {
                            LevelChunk chunk = world.getChunkSource().getChunkNow(cx, cz);
                            if (chunk == null) continue;
                            int chunkBlockZ = cz << 4;
                            int zFrom = Math.max(scanMinZ, chunkBlockZ) & 15;
                            int zTo = Math.min(scanMaxZ, chunkBlockZ + 15) & 15;

                            LevelChunkSection[] sections = chunk.getSections();
                            int secStart = Math.max(0, (scanMinY >> 4) - minSecY);
                            int secEnd = Math.min(sections.length - 1, (scanMaxY >> 4) - minSecY);

                            for (int secIdx = secStart; secIdx <= secEnd; secIdx++) {
                                LevelChunkSection section = sections[secIdx];
                                if (section == null || section.hasOnlyAir()) continue;
                                int sectionMinY = minWorldY + (secIdx << 4);
                                int yFrom = Math.max(scanMinY, sectionMinY) - sectionMinY;
                                int yTo = Math.min(scanMaxY, sectionMinY + 15) - sectionMinY;

                                visitor.baseX = chunkBlockX;
                                visitor.baseY = sectionMinY;
                                visitor.baseZ = chunkBlockZ;
                                FastSectionScanner.scanSection(
                                        section, xFrom, xTo, yFrom, yTo, zFrom, zTo,
                                        foreignMatcher, visitor
                                );
                            }
                        }
                    }
                    visitor.ourDistGrid = null;
                    visitor.ourDistFallback = null;
                    visitor.foreignLogsList = null;
                    visitor.foreignDedup = null;
                }

                // =========================================================================
                // PHASE 4: Voronoi-Pruned Foreign Canopy BFS (Skipped Completely on Isolated Trees!)
                // =========================================================================
                int foreignMinX = ourLeafMinX - MAX_LEAF_DISTANCE;
                int foreignMaxX = ourLeafMaxX + MAX_LEAF_DISTANCE;
                int foreignMinY = Math.max(world.getMinY(), ourLeafMinY - MAX_LEAF_DISTANCE);
                int foreignMaxY = Math.min(world.getMaxY() - 1, ourLeafMaxY + MAX_LEAF_DISTANCE);
                int foreignMinZ = ourLeafMinZ - MAX_LEAF_DISTANCE;
                int foreignMaxZ = ourLeafMaxZ + MAX_LEAF_DISTANCE;

                int fSX = foreignMaxX - foreignMinX + 1;
                int fSY = foreignMaxY - foreignMinY + 1;
                int fSZ = foreignMaxZ - foreignMinZ + 1;
                int fArea = fSX * fSY;
                long fVolLong = (long) fArea * fSZ;
                byte[] foreignDistGrid = null;
                Long2IntOpenHashMap foreignDistFallback = null;
                boolean ranForeignBfs = false;

                if (!foreignLogsList.isEmpty()) {
                    foreignUseGrid = fVolLong > 0L && fVolLong <= MAX_DIST_GRID_VOLUME;
                    foreignGridVol = foreignUseGrid ? (int) fVolLong : 0;
                    foreignDistGrid = foreignUseGrid ? s.ensureForeignDistGrid(foreignGridVol) : null;
                    foreignDistFallback = foreignUseGrid ? null : new Long2IntOpenHashMap(512);
                    if (foreignDistFallback != null) foreignDistFallback.defaultReturnValue(-1);

                    foreignResetCount = runVoronoiForeignBfs(
                            world, s, foreignLogsList.elements(), foreignLogsList.size(), effectiveLeafSpecies,
                            foreignMinX, foreignMaxX, foreignMinY, foreignMaxY, foreignMinZ, foreignMaxZ,
                            fSX, fArea, foreignUseGrid, foreignDistGrid, foreignDistFallback,
                            leafMinX, leafMaxX, leafMinY, leafMaxY, leafMinZ, leafMaxZ,
                            ourSX, ourArea, ourUseGrid, ourDistGrid, ourDistFallback
                    );
                    ranForeignBfs = true;
                }

                // =========================================================================
                // PHASE 5: Zero-Lookup Leaf Ownership + Second Anti-House Safety Guard
                // =========================================================================
                long[] candCoords = s.candCoords;
                int[] candGridIdx = s.candGridIdx;
                byte[] candKind = s.candKind;
                long[] leavesBuf = s.ensureLeavesToBreak(candCount);

                for (int i = 0; i < candCount; i++) {
                    long leafLong = candCoords[i];
                    int ourDist = ourUseGrid
                            ? (ourDistGrid[candGridIdx[i]] & 0x0F)
                            : (ourDistFallback.get(leafLong) & 0x0F);

                    boolean owned;
                    if (!ranForeignBfs) {
                        owned = true;
                    } else {
                        int foreignDist;
                        if (foreignUseGrid) {
                            int lx = BlockPos.getX(leafLong);
                            int ly = BlockPos.getY(leafLong);
                            int lz = BlockPos.getZ(leafLong);
                            if (lx >= foreignMinX && lx <= foreignMaxX && ly >= foreignMinY && ly <= foreignMaxY && lz >= foreignMinZ && lz <= foreignMaxZ) {
                                int fIdx = (lx - foreignMinX) + (ly - foreignMinY) * fSX + (lz - foreignMinZ) * fArea;
                                foreignDist = foreignDistGrid[fIdx];
                            } else {
                                foreignDist = -1;
                            }
                        } else {
                            foreignDist = foreignDistFallback.get(leafLong);
                        }
                        owned = (foreignDist == -1 || foreignDist > MAX_LEAF_DISTANCE || ourDist < foreignDist);
                    }

                    if (owned) {
                        byte kind = candKind[i];
                        if (kind != CAND_SHROOMLIGHT) {
                            ownedNaturalLeafCount++;
                            if (kind == CAND_AZALEA_LEAF) {
                                azaleaLeafCount++;
                            }
                        }
                        if (cfg.breakLeaves) {
                            leavesBuf[leavesFoundCount++] = leafLong;
                        }
                    }
                }

                if (ownedNaturalLeafCount < MIN_TREE_LEAVES) {
                    player.gameMode.destroyBlock(startPos);
                    return;
                }
            }

            final int fullTail = tail;
            final int breakCount = Math.min(fullTail, maxBlocks);
            final boolean hitLimit = fullTail > maxBlocks;

            // =========================================================================
            // PHASE 6: Mangrove Prop-Root Extension (optional, bounded to our trunk)
            // =========================================================================
            if (isTrunk && speciesId == TreeSpeciesCache.SPECIES_MANGROVE && cfg.clearMangroveRoots && !cfg.cutAboveOnly && !hitLimit) {
                extraRootsCount = collectMangroveRoots(
                        world, s, logQueue, fullTail,
                        tightMinX - 6, tightMaxX + 6, tightMinZ - 6, tightMaxZ + 6
                );
            }

            // =========================================================================
            // PHASE 7: Zero-Allocation Chunk-Cached Replant Position Detection
            // =========================================================================
            boolean leftStumpBelow = cutAboveOnly && TreeSpeciesCache.isLogOrMushroomStem(world.getBlockState(startPos.below()).getBlock());
            boolean shouldReplant = isTrunk && cfg.autoReplant && !hitLimit && !leftStumpBelow;
            long[] replantPositions = shouldReplant
                    ? findReplantPositions(world, s, logQueue, fullTail, s.extraRoots, extraRootsCount, startLong, speciesId)
                    : null;
            boolean preferAzaleaReplant = (speciesId == TreeSpeciesCache.SPECIES_OAK
                    && azaleaLeafCount > 0 && azaleaLeafCount * 2 >= ownedNaturalLeafCount);

            // =========================================================================
            // PHASE 7.5: TOP_DOWN Mode Session Init & First Step (tall trees + mushrooms + exact 2x2 replant!)
            // =========================================================================
            if (isTrunk && cfg.isTopDownMode() && breakCount > 1) {
                long[] sessionLogs = Arrays.copyOf(logQueue, breakCount);
                long[] sortedCanopy = leavesFoundCount > 0
                        ? sortDescendingByY(s.leavesToBreak, leavesFoundCount)
                        : null;
                long[] sessionRoots = extraRootsCount > 0
                        ? Arrays.copyOf(s.extraRoots, extraRootsCount)
                        : null;
                TopDownTreeSession session = new TopDownTreeSession(
                        world, targetBlock, bridgeBlock, speciesId,
                        shouldReplant, preferAzaleaReplant, replantPositions,
                        sessionLogs, breakCount, sortedCanopy, sessionRoots, world.getGameTime()
                );
                int slot = registerTopDownSession(session, world.getGameTime());
                executeTopDownStep(slot, world, player, startLong, damagePerBlock);
                return;
            }

            // =========================================================================
            // PHASE 8: Zero-Copy Instant Execution OR 192-Blocks/Tick Mega-Tree Streaming
            // =========================================================================
            int totalFreeCount = extraRootsCount + leavesFoundCount;
            int tick0Logs = Math.min(breakCount, MAX_INSTANT_BATCH_BLOCKS);
            int remainingBudget = MAX_INSTANT_BATCH_BLOCKS - tick0Logs;
            boolean allLogsFitTick0 = (tick0Logs >= breakCount);
            int tick0Free = (allLogsFitTick0 && remainingBudget > 0 && totalFreeCount > 0)
                    ? Math.min(totalFreeCount, remainingBudget)
                    : 0;
            boolean finishesInTick0 = allLogsFitTick0 && tick0Free >= totalFreeCount;

            // Zero-copy fast path (~95% of all trees!): reuse s.leavesToBreak directly with 0 array allocation!
            long[] freeBlocks = null;
            if (totalFreeCount > 0) {
                if (extraRootsCount == 0 && finishesInTick0) {
                    freeBlocks = s.leavesToBreak;
                } else {
                    freeBlocks = new long[totalFreeCount];
                    if (extraRootsCount > 0) {
                        System.arraycopy(s.extraRoots, 0, freeBlocks, 0, extraRootsCount);
                    }
                    if (leavesFoundCount > 0) {
                        System.arraycopy(s.leavesToBreak, 0, freeBlocks, extraRootsCount, leavesFoundCount);
                    }
                }
            }

            // Freeze a tool snapshot only if this mega-tree will stream across multiple ticks
            ItemStack streamToolSnapshot = (!finishesInTick0 && !player.isCreative())
                    ? player.getMainHandItem().copy()
                    : null;

            int tick0Packed = executeTreeSlice(
                    world, player, targetBlock, speciesId,
                    isTrunk, damagePerBlock, true, true,
                    null,
                    logQueue, 0, tick0Logs,
                    freeBlocks, 0, tick0Free,
                    finishesInTick0 && shouldReplant,
                    preferAzaleaReplant, replantPositions
            );
            int tick0LogsBroken = tick0Packed >>> 1;
            boolean tick0Stopped = (tick0Packed & 1) != 0;

            boolean willStream = !finishesInTick0 && !tick0Stopped && tick0LogsBroken > 0;
            if (willStream) {
                long[] logsCopy = Arrays.copyOf(logQueue, breakCount);
                activeStreamJobs.offer(new StreamedTreeJob(
                        world, player, targetBlock, speciesId,
                        isTrunk, damagePerBlock, preferAzaleaReplant,
                        shouldReplant, hitLimit, fullTail, maxBlocks,
                        replantPositions, streamToolSnapshot,
                        logsCopy, breakCount, tick0Logs, tick0LogsBroken,
                        freeBlocks != null ? freeBlocks : new long[0], totalFreeCount, tick0Free
                ));
            } else if (hitLimit && tick0LogsBroken > 0) {
                player.sendOverlayMessage(Component.literal("§eTree Miner: Felled " + tick0LogsBroken + "/" + fullTail
                        + " logs (limit: " + maxBlocks + "). Raise block limit for giant trees."));
            }
        } finally {
            IS_MINING.set(false);
            if (ourUseGrid && ourResetCount > 0) {
                resetDistGrid(true, s.ourDistGrid, ourGridVol, s.ourDistReset, ourResetCount, null);
            }
            if (foreignUseGrid && foreignResetCount > 0) {
                resetDistGrid(true, s.foreignDistGrid, foreignGridVol, s.foreignDistReset, foreignResetCount, null);
            }
            if (s.foreignLogsDedup.size() > 256) {
                s.foreignLogsDedup.clear();
                s.foreignLogsDedup.trim(128);
            }
        }
    }

    /** Picks the highest-Y (tie-breaking by farthest XZ from startPos, keeping startPos last) log for TOP_DOWN mode. */
    public static int pickTopDownLogIndex(long[] logs, int count, int startX, int startZ) {
        int bestIdx = 0;
        int bestY = Integer.MIN_VALUE;
        int bestDistSq = -1;
        for (int i = 1; i < count; i++) {
            long p = logs[i];
            int y = BlockPos.getY(p);
            int dx = BlockPos.getX(p) - startX;
            int dz = BlockPos.getZ(p) - startZ;
            int d2 = dx * dx + dz * dz;
            if (y > bestY || (y == bestY && d2 > bestDistSq)) {
                bestY = y;
                bestDistSq = d2;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    /** O(N) counting sort by descending Y for smooth top-down canopy peeling. */
    private static long[] sortDescendingByY(long[] coords, int count) {
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            int y = BlockPos.getY(coords[i]);
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        int span = maxY - minY + 1;
        if (span <= 1 || span > 512) {
            return Arrays.copyOf(coords, count);
        }
        int[] bucketCounts = new int[span];
        for (int i = 0; i < count; i++) {
            bucketCounts[maxY - BlockPos.getY(coords[i])]++;
        }
        int offset = 0;
        for (int b = 0; b < span; b++) {
            int c = bucketCounts[b];
            bucketCounts[b] = offset;
            offset += c;
        }
        long[] out = new long[count];
        for (int i = 0; i < count; i++) {
            long p = coords[i];
            int b = maxY - BlockPos.getY(p);
            out[bucketCounts[b]++] = p;
        }
        return out;
    }

    private static int findActiveTopDownSession(ServerLevel level, Block targetBlock, long startLong) {
        long now = level.getGameTime();
        for (int i = 0; i < MAX_TOP_DOWN_SESSIONS; i++) {
            TopDownTreeSession sess = topDownSessions[i];
            if (sess == null) continue;
            long age = now - sess.lastActiveTick;
            if (age < 0L || age > TOP_DOWN_SESSION_TTL_TICKS) {
                topDownSessions[i] = null;
                continue;
            }
            if (sess.level == level && sess.targetBlock == targetBlock && sess.remainingLogSet.contains(startLong)) {
                return i;
            }
        }
        return -1;
    }

    private static int registerTopDownSession(TopDownTreeSession session, long nowTick) {
        int oldestSlot = 0;
        long oldestTick = Long.MAX_VALUE;
        for (int i = 0; i < MAX_TOP_DOWN_SESSIONS; i++) {
            TopDownTreeSession existing = topDownSessions[i];
            if (existing == null) {
                topDownSessions[i] = session;
                return i;
            }
            long age = nowTick - existing.lastActiveTick;
            if (age < 0L || age > TOP_DOWN_SESSION_TTL_TICKS) {
                topDownSessions[i] = session;
                return i;
            }
            if (existing.lastActiveTick < oldestTick) {
                oldestTick = existing.lastActiveTick;
                oldestSlot = i;
            }
        }
        topDownSessions[oldestSlot] = session;
        return oldestSlot;
    }

    /**
     * Pops the highest remaining valid trunk log in {@code session} along with any canopy layer
     * strictly above {@code newMaxLogY + 1}, or finalizes the tree (final log + leftover canopy +
     * Mangrove roots + exact 1x1 / 2x2 auto-replant) when {@code startLong} is the last standing log.
     */
    private static void executeTopDownStep(
            int sessionSlot,
            ServerLevel world,
            ServerPlayer player,
            long startLong,
            boolean damagePerBlock
    ) {
        TopDownTreeSession session = topDownSessions[sessionSlot];
        if (session == null) return;

        ThreadScratch s = SCRATCH.get();
        int startX = BlockPos.getX(startLong);
        int startZ = BlockPos.getZ(startLong);
        BlockPos.MutableBlockPos mut = s.mutA;
        LevelChunk cachedChunk = null;
        long cachedChunkKey = Long.MIN_VALUE;

        // Compact away any logs that were externally broken and locate the highest remaining non-start log
        int bestIdx = -1;
        int bestY = Integer.MIN_VALUE;
        int bestDistSq = -1;
        int i = 0;
        while (i < session.remainingLogCount) {
            long p = session.remainingLogs[i];
            if (p == startLong) {
                i++;
                continue;
            }
            int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
            long ck = ChunkPos.pack(x >> 4, z >> 4);
            if (ck != cachedChunkKey) {
                cachedChunk = world.getChunkSource().getChunkNow(x >> 4, z >> 4);
                cachedChunkKey = ck;
            }
            mut.set(x, y, z);
            BlockState st = cachedChunk != null ? cachedChunk.getBlockState(mut) : world.getBlockState(mut);
            if (!session.matchesTrunkBlock(st.getBlock())) {
                session.remainingLogSet.remove(p);
                session.remainingLogs[i] = session.remainingLogs[--session.remainingLogCount];
                continue;
            }
            int dx = x - startX;
            int dz = z - startZ;
            int d2 = dx * dx + dz * dz;
            if (y > bestY || (y == bestY && d2 > bestDistSq)) {
                bestY = y;
                bestDistSq = d2;
                bestIdx = i;
            }
            i++;
        }

        if (bestIdx != -1) {
            long poppedLog = session.remainingLogs[bestIdx];
            session.remainingLogs[bestIdx] = session.remainingLogs[--session.remainingLogCount];
            session.remainingLogSet.remove(poppedLog);

            int newMaxLogY = BlockPos.getY(startLong);
            for (int j = 0; j < session.remainingLogCount; j++) {
                int ly = BlockPos.getY(session.remainingLogs[j]);
                if (ly > newMaxLogY) newMaxLogY = ly;
            }

            long[] canopy = session.pendingCanopy;
            int canopyFrom = session.canopyCursor;
            int canopyTo = canopyFrom;
            if (canopy != null) {
                int peelCap = Math.min(canopy.length, canopyFrom + (MAX_INSTANT_BATCH_BLOCKS - 1));
                int peelThresholdY = newMaxLogY + 1;
                while (canopyTo < peelCap && BlockPos.getY(canopy[canopyTo]) > peelThresholdY) {
                    canopyTo++;
                }
            }

            s.singleLogBuf[0] = poppedLog;
            int packed = executeTreeSlice(
                    world, player, session.targetBlock, session.speciesId,
                    true, damagePerBlock, !session.chargedSingleDurability, true,
                    null,
                    s.singleLogBuf, 0, 1,
                    canopy, canopyFrom, canopyTo,
                    false, false, null
            );
            int broken = packed >>> 1;
            boolean stopped = (packed & 1) != 0;
            if (stopped && broken == 0) {
                // Tool safety net stopped before breaking the popped log; restore it to the session
                session.remainingLogs[session.remainingLogCount++] = poppedLog;
                session.remainingLogSet.add(poppedLog);
                return;
            }
            if (broken > 0) {
                session.chargedSingleDurability = true;
            }
            session.canopyCursor = canopyTo;
            session.lastActiveTick = world.getGameTime();
            return;
        }

        // Final log in this TOP_DOWN tree: release session, sweep any remaining canopy + roots, and auto-replant!
        topDownSessions[sessionSlot] = null;

        int remCanopy = (session.pendingCanopy != null) ? Math.max(0, session.pendingCanopy.length - session.canopyCursor) : 0;
        int remRoots = (session.pendingRoots != null) ? session.pendingRoots.length : 0;
        int totalFinalFree = remRoots + remCanopy;

        long[] finalFree = null;
        int finalFreeOffset = 0;
        if (totalFinalFree > 0) {
            if (remRoots == 0) {
                finalFree = session.pendingCanopy;
                finalFreeOffset = session.canopyCursor;
            } else if (remCanopy == 0) {
                finalFree = session.pendingRoots;
                finalFreeOffset = 0;
            } else {
                finalFree = new long[totalFinalFree];
                System.arraycopy(session.pendingRoots, 0, finalFree, 0, remRoots);
                System.arraycopy(session.pendingCanopy, session.canopyCursor, finalFree, remRoots, remCanopy);
                finalFreeOffset = 0;
            }
        }

        int tick0FreeLen = Math.min(totalFinalFree, MAX_INSTANT_BATCH_BLOCKS - 1);
        boolean finishesNow = (tick0FreeLen >= totalFinalFree);
        ItemStack streamToolSnapshot = (!finishesNow && !player.isCreative())
                ? player.getMainHandItem().copy()
                : null;

        s.singleLogBuf[0] = startLong;
        int packed = executeTreeSlice(
                world, player, session.targetBlock, session.speciesId,
                true, damagePerBlock, !session.chargedSingleDurability, true,
                null,
                s.singleLogBuf, 0, 1,
                finalFree, finalFreeOffset, finalFreeOffset + tick0FreeLen,
                finishesNow && session.shouldReplant,
                session.preferAzaleaReplant, session.replantPositions
        );
        int broken = packed >>> 1;
        boolean stopped = (packed & 1) != 0;

        if (!finishesNow && !stopped && broken > 0 && finalFree != null) {
            long[] streamFree = (finalFreeOffset == 0 && finalFree.length == totalFinalFree)
                    ? finalFree
                    : Arrays.copyOfRange(finalFree, finalFreeOffset, finalFreeOffset + totalFinalFree);
            activeStreamJobs.offer(new StreamedTreeJob(
                    world, player, session.targetBlock, session.speciesId,
                    true, damagePerBlock, session.preferAzaleaReplant,
                    session.shouldReplant, false, 1, 1,
                    session.replantPositions, streamToolSnapshot,
                    new long[0], 0, 0, broken,
                    streamFree, totalFinalFree, tick0FreeLen
            ));
        }
    }

    private static void resetDistGrid(
            boolean useGrid, byte[] grid, int gridVol, int[] resetBuf, int resetCount, Long2IntOpenHashMap fallback
    ) {
        if (useGrid) {
            if (resetCount > (gridVol >>> 2)) {
                Arrays.fill(grid, 0, gridVol, (byte) -1);
            } else {
                for (int i = 0; i < resetCount; i++) {
                    grid[resetBuf[i]] = -1;
                }
            }
        } else if (fallback != null) {
            fallback.clear();
        }
    }

    /**
     * Phase 2: Closed-Component 6-connected leaf BFS seeded from our trunk logs.
     * Collects adjacent foreign logs directly for FREE and tracks whether any depth-6 boundary leaf
     * borders an external matching leaf ({@code frontierLeaked}) — skipping Phase 3 completely on ~90%+ of trees!
     */
    private static void runOurCanopyBfs(
            ServerLevel world,
            ThreadScratch s,
            long[] logSources,
            int sourceCount,
            int speciesId,
            int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
            int sx, int area,
            boolean useGrid,
            byte[] distGrid,
            Long2IntOpenHashMap fallback,
            LongArrayList foreignLogsList,
            LongOpenHashSet foreignDedup,
            int[] outStats
    ) {
        long[] queue = s.ensureLeafQueue(Math.max(512, sourceCount * 4));
        int[] resetBuf = s.ourDistReset;
        int head = 0;
        int tail = 0;
        int resetCount = 0;
        int candCount = 0;
        int rawNaturalCount = 0;
        int lMinX = Integer.MAX_VALUE, lMaxX = Integer.MIN_VALUE;
        int lMinY = Integer.MAX_VALUE, lMaxY = Integer.MIN_VALUE;
        int lMinZ = Integer.MAX_VALUE, lMaxZ = Integer.MIN_VALUE;
        boolean frontierLeaked = false;
        int leakMinX = Integer.MAX_VALUE, leakMaxX = Integer.MIN_VALUE;
        int leakMinY = Integer.MAX_VALUE, leakMaxY = Integer.MIN_VALUE;
        int leakMinZ = Integer.MAX_VALUE, leakMaxZ = Integer.MIN_VALUE;

        int worldMinY = world.getMinY();
        int worldMaxY = world.getMaxY() - 1;
        SectionCanopyLookup canopyLookup = s.canopyLookup;
        canopyLookup.begin(world, speciesId);

        try {
            for (int i = 0; i < sourceCount; i++) {
                long log = logSources[i];
                int lx = BlockPos.getX(log), ly = BlockPos.getY(log), lz = BlockPos.getZ(log);
                if (lx < minX || lx > maxX || ly < minY || ly > maxY || lz < minZ || lz > maxZ) continue;
                if (useGrid) {
                    int idx = (lx - minX) + (ly - minY) * sx + (lz - minZ) * area;
                    if (distGrid[idx] == -1) {
                        distGrid[idx] = 0;
                        if (resetCount >= resetBuf.length) resetBuf = s.ensureOurDistReset(resetCount + 1);
                        resetBuf[resetCount++] = idx;
                    }
                } else {
                    fallback.put(log, 0);
                }
                if (tail >= queue.length) queue = s.ensureLeafQueue(tail + 64);
                queue[tail++] = log;
            }

            while (head < tail) {
                long cur = queue[head++];
                int cx = BlockPos.getX(cur);
                int cy = BlockPos.getY(cur);
                int cz = BlockPos.getZ(cur);

                int baseIdx = useGrid ? ((cx - minX) + (cy - minY) * sx + (cz - minZ) * area) : 0;
                int curDist = useGrid ? (distGrid[baseIdx] & 0x0F) : (fallback.get(cur) & 0x0F);
                boolean atBoundary = (curDist >= MAX_LEAF_DISTANCE);
                int nextDist = curDist + 1;

                int localX = cx & 15;
                int localY = cy & 15;
                int localZ = cz & 15;
                boolean insideSection = (localX >= 1 && localX <= 14 && localY >= 1 && localY <= 14 && localZ >= 1 && localZ <= 14);
                SectionCanopyLookup.CachedSection slot = insideSection ? canopyLookup.resolveSlot(cx, cy, cz) : null;
                if (insideSection && (slot == null || !slot.hasInteresting())) {
                    continue;
                }

                for (int d = 0; d < 6; d++) {
                    int ox = OFFSET_X_6[d], oy = OFFSET_Y_6[d], oz = OFFSET_Z_6[d];
                    int nx = cx + ox, ny = cy + oy, nz = cz + oz;
                    if (ny < worldMinY || ny > worldMaxY) continue;

                    boolean inBox = (nx >= minX && nx <= maxX && ny >= minY && ny <= maxY && nz >= minZ && nz <= maxZ);
                    int nIdx = 0;
                    long nLong = 0L;
                    if (inBox) {
                        if (useGrid) {
                            nIdx = baseIdx + ox + oy * sx + oz * area;
                            if (distGrid[nIdx] != -1) continue;
                        } else {
                            nLong = BlockPos.asLong(nx, ny, nz);
                            if (fallback.get(nLong) != -1) continue;
                        }
                    } else if (!atBoundary) {
                        continue;
                    }

                    byte cls = insideSection
                            ? slot.classifyLocal(canopyLookup, localX + ox, localY + oy, localZ + oz)
                            : canopyLookup.classify(nx, ny, nz);
                    if (cls == SectionCanopyLookup.CLASS_NONE) {
                        continue;
                    }

                    // Any CLASS_LOG not already marked 0 in ourDistGrid is guaranteed to be a foreign log!
                    if (cls == SectionCanopyLookup.CLASS_LOG) {
                        long fLong = (inBox && !useGrid) ? nLong : BlockPos.asLong(nx, ny, nz);
                        if (foreignDedup.add(fLong)) {
                            foreignLogsList.add(fLong);
                        }
                        continue;
                    }

                    // At depth 6: only record whether an unvisited external leaf leaks across the boundary
                    if (atBoundary) {
                        if (SectionCanopyLookup.isWalkableLeaf(cls)) {
                            frontierLeaked = true;
                            if (cx < leakMinX) leakMinX = cx; if (cx > leakMaxX) leakMaxX = cx;
                            if (cy < leakMinY) leakMinY = cy; if (cy > leakMaxY) leakMaxY = cy;
                            if (cz < leakMinZ) leakMinZ = cz; if (cz > leakMaxZ) leakMaxZ = cz;
                        }
                        continue;
                    }

                    if (useGrid) {
                        nLong = BlockPos.asLong(nx, ny, nz);
                    }

                    if (cls == SectionCanopyLookup.CLASS_SHROOMLIGHT) {
                        int stored = nextDist | 0x20;
                        if (useGrid) {
                            distGrid[nIdx] = (byte) stored;
                            if (resetCount >= resetBuf.length) resetBuf = s.ensureOurDistReset(resetCount + 1);
                            resetBuf[resetCount++] = nIdx;
                        } else {
                            fallback.put(nLong, stored);
                        }
                        s.ensureCandidateCapacity(candCount + 1);
                        s.candCoords[candCount] = nLong;
                        s.candGridIdx[candCount] = nIdx;
                        s.candKind[candCount] = CAND_SHROOMLIGHT;
                        candCount++;
                        lMinX = Math.min(lMinX, nx); lMaxX = Math.max(lMaxX, nx);
                        lMinY = Math.min(lMinY, ny); lMaxY = Math.max(lMaxY, ny);
                        lMinZ = Math.min(lMinZ, nz); lMaxZ = Math.max(lMaxZ, nz);

                        // Nether edge case: check if this Shroomlight directly touches a foreign Crimson/Warped stem
                        for (int sd = 0; sd < 6; sd++) {
                            int sxOff = OFFSET_X_6[sd], syOff = OFFSET_Y_6[sd], szOff = OFFSET_Z_6[sd];
                            if (sxOff == -ox && syOff == -oy && szOff == -oz) continue;
                            int snx = nx + sxOff, sny = ny + syOff, snz = nz + szOff;
                            if (sny < worldMinY || sny > worldMaxY) continue;
                            if (snx >= minX && snx <= maxX && sny >= minY && sny <= maxY && snz >= minZ && snz <= maxZ) {
                                int sDist = useGrid
                                        ? distGrid[(snx - minX) + (sny - minY) * sx + (snz - minZ) * area]
                                        : fallback.get(BlockPos.asLong(snx, sny, snz));
                                if (sDist == 0) continue; // our own stem
                            }
                            if (canopyLookup.classify(snx, sny, snz) == SectionCanopyLookup.CLASS_LOG) {
                                long fLong = BlockPos.asLong(snx, sny, snz);
                                if (foreignDedup.add(fLong)) {
                                    foreignLogsList.add(fLong);
                                }
                            }
                        }
                        continue;
                    }

                    boolean persistent = (cls == SectionCanopyLookup.CLASS_PERSISTENT_LEAF);
                    int stored = persistent ? (nextDist | 0x40) : nextDist;
                    if (useGrid) {
                        distGrid[nIdx] = (byte) stored;
                        if (resetCount >= resetBuf.length) resetBuf = s.ensureOurDistReset(resetCount + 1);
                        resetBuf[resetCount++] = nIdx;
                    } else {
                        fallback.put(nLong, stored);
                    }

                    if (!persistent) {
                        s.ensureCandidateCapacity(candCount + 1);
                        s.candCoords[candCount] = nLong;
                        s.candGridIdx[candCount] = nIdx;
                        s.candKind[candCount] = (cls == SectionCanopyLookup.CLASS_AZALEA_NATURAL_LEAF)
                                ? CAND_AZALEA_LEAF
                                : CAND_NATURAL_LEAF;
                        candCount++;
                        rawNaturalCount++;
                        lMinX = Math.min(lMinX, nx); lMaxX = Math.max(lMaxX, nx);
                        lMinY = Math.min(lMinY, ny); lMaxY = Math.max(lMaxY, ny);
                        lMinZ = Math.min(lMinZ, nz); lMaxZ = Math.max(lMaxZ, nz);
                    }

                    // Enqueue up to MAX_LEAF_DISTANCE so depth-6 boundary leaves check for leaks/foreign logs
                    if (nextDist <= MAX_LEAF_DISTANCE) {
                        if (tail >= queue.length) queue = s.ensureLeafQueue(tail + 64);
                        queue[tail++] = nLong;
                    }
                }
            }
        } finally {
            canopyLookup.end();
        }

        outStats[0] = resetCount;
        outStats[1] = candCount;
        outStats[2] = rawNaturalCount;
        outStats[3] = lMinX;
        outStats[4] = lMaxX;
        outStats[5] = lMinY;
        outStats[6] = lMaxY;
        outStats[7] = lMinZ;
        outStats[8] = lMaxZ;
        outStats[9] = frontierLeaked ? 1 : 0;
        outStats[10] = leakMinX;
        outStats[11] = leakMaxX;
        outStats[12] = leakMinY;
        outStats[13] = leakMaxY;
        outStats[14] = leakMinZ;
        outStats[15] = leakMaxZ;
    }

    /**
     * Phase 4: Foreign canopy BFS with mathematically exact Voronoi bisector pruning.
     */
    private static int runVoronoiForeignBfs(
            ServerLevel world,
            ThreadScratch s,
            long[] foreignLogs,
            int sourceCount,
            int speciesId,
            int fMinX, int fMaxX, int fMinY, int fMaxY, int fMinZ, int fMaxZ,
            int fSX, int fArea,
            boolean fUseGrid,
            byte[] fDistGrid,
            Long2IntOpenHashMap fFallback,
            int ourMinX, int ourMaxX, int ourMinY, int ourMaxY, int ourMinZ, int ourMaxZ,
            int ourSX, int ourArea,
            boolean ourUseGrid,
            byte[] ourDistGrid,
            Long2IntOpenHashMap ourFallback
    ) {
        long[] queue = s.ensureLeafQueue(Math.max(512, sourceCount * 4));
        int[] resetBuf = s.foreignDistReset;
        int head = 0;
        int tail = 0;
        int resetCount = 0;

        SectionCanopyLookup canopyLookup = s.canopyLookup;
        canopyLookup.begin(world, speciesId);

        try {
            for (int i = 0; i < sourceCount; i++) {
                long log = foreignLogs[i];
                int lx = BlockPos.getX(log), ly = BlockPos.getY(log), lz = BlockPos.getZ(log);
                if (lx < fMinX || lx > fMaxX || ly < fMinY || ly > fMaxY || lz < fMinZ || lz > fMaxZ) continue;
                if (fUseGrid) {
                    int idx = (lx - fMinX) + (ly - fMinY) * fSX + (lz - fMinZ) * fArea;
                    if (fDistGrid[idx] == -1) {
                        fDistGrid[idx] = 0;
                        if (resetCount >= resetBuf.length) resetBuf = s.ensureForeignDistReset(resetCount + 1);
                        resetBuf[resetCount++] = idx;
                    }
                } else {
                    fFallback.put(log, 0);
                }
                if (tail >= queue.length) queue = s.ensureLeafQueue(tail + 64);
                queue[tail++] = log;
            }

            while (head < tail) {
                long cur = queue[head++];
                int cx = BlockPos.getX(cur);
                int cy = BlockPos.getY(cur);
                int cz = BlockPos.getZ(cur);

                int baseIdx = fUseGrid ? ((cx - fMinX) + (cy - fMinY) * fSX + (cz - fMinZ) * fArea) : 0;
                int curDist = fUseGrid ? fDistGrid[baseIdx] : fFallback.get(cur);
                if (curDist >= MAX_LEAF_DISTANCE) continue;
                int nextDist = curDist + 1;

                int localX = cx & 15;
                int localY = cy & 15;
                int localZ = cz & 15;
                boolean insideSection = (localX >= 1 && localX <= 14 && localY >= 1 && localY <= 14 && localZ >= 1 && localZ <= 14);
                SectionCanopyLookup.CachedSection slot = insideSection ? canopyLookup.resolveSlot(cx, cy, cz) : null;
                if (insideSection && (slot == null || !slot.hasInteresting())) {
                    continue;
                }

                for (int d = 0; d < 6; d++) {
                    int ox = OFFSET_X_6[d], oy = OFFSET_Y_6[d], oz = OFFSET_Z_6[d];
                    int nx = cx + ox, ny = cy + oy, nz = cz + oz;
                    if (nx < fMinX || nx > fMaxX || ny < fMinY || ny > fMaxY || nz < fMinZ || nz > fMaxZ) continue;

                    int nIdx = 0;
                    long nLong = 0L;
                    if (fUseGrid) {
                        nIdx = baseIdx + ox + oy * fSX + oz * fArea;
                        if (fDistGrid[nIdx] != -1) continue;
                    } else {
                        nLong = BlockPos.asLong(nx, ny, nz);
                        if (fFallback.get(nLong) != -1) continue;
                    }

                    byte cls = insideSection
                            ? slot.classifyLocal(canopyLookup, localX + ox, localY + oy, localZ + oz)
                            : canopyLookup.classify(nx, ny, nz);
                    if (cls == SectionCanopyLookup.CLASS_NONE || cls == SectionCanopyLookup.CLASS_LOG) {
                        continue;
                    }

                    if (fUseGrid) {
                        fDistGrid[nIdx] = (byte) nextDist;
                        if (resetCount >= resetBuf.length) resetBuf = s.ensureForeignDistReset(resetCount + 1);
                        resetBuf[resetCount++] = nIdx;
                        nLong = BlockPos.asLong(nx, ny, nz);
                    } else {
                        fFallback.put(nLong, nextDist);
                    }

                    if (cls == SectionCanopyLookup.CLASS_SHROOMLIGHT || nextDist >= MAX_LEAF_DISTANCE) {
                        continue;
                    }

                    int ourRaw = -1;
                    if (nx >= ourMinX && nx <= ourMaxX && ny >= ourMinY && ny <= ourMaxY && nz >= ourMinZ && nz <= ourMaxZ) {
                        ourRaw = ourUseGrid
                                ? ourDistGrid[(nx - ourMinX) + (ny - ourMinY) * ourSX + (nz - ourMinZ) * ourArea]
                                : ourFallback.get(nLong);
                    }
                    if (ourRaw >= 0 && nextDist > (ourRaw & 0x0F)) {
                        continue;
                    }

                    if (tail >= queue.length) queue = s.ensureLeafQueue(tail + 64);
                    queue[tail++] = nLong;
                }
            }
        } finally {
            canopyLookup.end();
        }
        return resetCount;
    }

    private static int collectMangroveRoots(
            ServerLevel world,
            ThreadScratch s,
            long[] logs,
            int logCount,
            int minX, int maxX, int minZ, int maxZ
    ) {
        Block mangroveRoots = TreeSpeciesCache.getMangroveRootsBlock();
        if (mangroveRoots == null) return 0;

        long[] outRoots = s.extraRoots;
        int outCount = 0;
        LongOpenHashSet visited = s.minedSet;
        visited.clear();

        long[] queue = s.ensureLeafQueue(Math.max(256, logCount + MAX_MANGROVE_ROOTS));
        int head = 0;
        int tail = 0;
        for (int i = 0; i < logCount; i++) {
            long p = logs[i];
            visited.add(p);
            queue[tail++] = p;
        }

        SectionTrunkLookup rootLookup = s.trunkLookup;
        rootLookup.begin(world, mangroveRoots, null);
        try {
            while (head < tail && outCount < MAX_MANGROVE_ROOTS) {
                long cur = queue[head++];
                int cx = BlockPos.getX(cur);
                int cy = BlockPos.getY(cur);
                int cz = BlockPos.getZ(cur);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dy = -1; dy <= 0; dy++) {
                            if (dx == 0 && dy == 0 && dz == 0) continue;
                            int nx = cx + dx, ny = cy + dy, nz = cz + dz;
                            if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                            long np = BlockPos.asLong(nx, ny, nz);
                            if (!visited.add(np)) continue;
                            if (rootLookup.isTarget(nx, ny, nz)) {
                                outRoots[outCount++] = np;
                                if (outCount >= MAX_MANGROVE_ROOTS) break;
                                queue[tail++] = np;
                            }
                        }
                        if (outCount >= MAX_MANGROVE_ROOTS) break;
                    }
                    if (outCount >= MAX_MANGROVE_ROOTS) break;
                }
            }
        } finally {
            rootLookup.end();
            visited.clear();
        }
        return outCount;
    }

    /**
     * Zero-allocation, chunk-cached replant position detector:
     * - Restricts 2x2 footprint search strictly to species that actually grow as 2x2 giant trees
     *   (prevents thick 3x3 Nether Crimson/Warped Huge Fungi from asking for 4 fungi!).
     * - Handles Mangrove trees perched above prop roots or shallow swamp water.
     */
    private static long[] findReplantPositions(
            ServerLevel world,
            ThreadScratch s,
            long[] logQueue,
            int logCount,
            long[] extraRoots,
            int extraRootsCount,
            long startLong,
            int speciesId
    ) {
        long lowestLogLong = startLong;
        int lowestY = BlockPos.getY(startLong);
        for (int i = 1; i < logCount; i++) {
            long p = logQueue[i];
            int py = BlockPos.getY(p);
            if (py < lowestY) {
                lowestLogLong = p;
                lowestY = py;
            }
        }

        BlockPos.MutableBlockPos mut = s.mutA;
        LevelChunk cachedChunk = null;
        long cachedChunkKey = Long.MIN_VALUE;

        if (speciesId == TreeSpeciesCache.SPECIES_MANGROVE) {
            int bx = BlockPos.getX(lowestLogLong);
            int bz = BlockPos.getZ(lowestLogLong);
            cachedChunk = world.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
            if (cachedChunk != null) {
                for (int y = lowestY; y >= Math.max(world.getMinY() + 1, lowestY - 8); y--) {
                    mut.set(bx, y - 1, bz);
                    if (TreeSpeciesCache.isNaturalSoil(cachedChunk.getBlockState(mut))) {
                        return new long[]{BlockPos.asLong(bx, y, bz)};
                    }
                }
            }
            int bestRootY = Integer.MAX_VALUE;
            long bestRootGround = Long.MIN_VALUE;
            for (int i = 0; i < extraRootsCount; i++) {
                long rp = extraRoots[i];
                int ry = BlockPos.getY(rp);
                if (ry < bestRootY) {
                    int rx = BlockPos.getX(rp), rz = BlockPos.getZ(rp);
                    long ck = ChunkPos.pack(rx >> 4, rz >> 4);
                    if (ck != cachedChunkKey) {
                        cachedChunk = world.getChunkSource().getChunkNow(rx >> 4, rz >> 4);
                        cachedChunkKey = ck;
                    }
                    if (cachedChunk != null) {
                        mut.set(rx, ry - 1, rz);
                        if (TreeSpeciesCache.isNaturalSoil(cachedChunk.getBlockState(mut))) {
                            bestRootY = ry;
                            bestRootGround = rp;
                        }
                    }
                }
            }
            return new long[]{bestRootGround != Long.MIN_VALUE ? bestRootGround : lowestLogLong};
        }

        // Species that never grow from 2x2 saplings (e.g. Oak, Birch, Cherry, Acacia, Nether Fungi, Mushrooms):
        // prefer the lowest log actually resting on natural soil so drooping hillside branches never break replanting!
        if (!TreeSpeciesCache.canGrowAsGiant2x2(speciesId)) {
            return new long[]{findLowestGroundedLog(world, s, logQueue, logCount, lowestLogLong)};
        }

        // 2x2-capable species (Spruce, Jungle, Dark Oak, Pale Oak, modded): detect flat 2x2 base in [lowestY..lowestY+3]
        int maxScanY = lowestY + 3;
        long[] lowerLogs = s.lowerLogsBuf;
        int lowerCount = 0;
        for (int i = 0; i < logCount && lowerCount < lowerLogs.length; i++) {
            long p = logQueue[i];
            int py = BlockPos.getY(p);
            if (py >= lowestY && py <= maxScanY) {
                lowerLogs[lowerCount++] = p;
            }
        }

        for (int y = lowestY; y <= maxScanY; y++) {
            int layerCount = 0;
            for (int i = 0; i < lowerCount; i++) {
                if (BlockPos.getY(lowerLogs[i]) == y) layerCount++;
            }
            if (layerCount < 4) continue;

            long[] bestSquare = null;
            int bestGroundContacts = -1;

            for (int i = 0; i < lowerCount; i++) {
                long p = lowerLogs[i];
                if (BlockPos.getY(p) != y) continue;
                int x = BlockPos.getX(p), z = BlockPos.getZ(p);
                long p10 = BlockPos.asLong(x + 1, y, z);
                long p01 = BlockPos.asLong(x, y, z + 1);
                long p11 = BlockPos.asLong(x + 1, y, z + 1);
                if (!containsLong(lowerLogs, lowerCount, p10)
                        || !containsLong(lowerLogs, lowerCount, p01)
                        || !containsLong(lowerLogs, lowerCount, p11)) {
                    continue;
                }

                int groundContacts = 0;
                int supportedCorners = 0;
                long c0 = p, c1 = p10, c2 = p01, c3 = p11;
                for (int c = 0; c < 4; c++) {
                    long corner = (c == 0) ? c0 : (c == 1) ? c1 : (c == 2) ? c2 : c3;
                    int cx = BlockPos.getX(corner), cz = BlockPos.getZ(corner);
                    if (containsLong(lowerLogs, lowerCount, BlockPos.asLong(cx, y - 1, cz))) {
                        supportedCorners++;
                        continue;
                    }
                    long ck = ChunkPos.pack(cx >> 4, cz >> 4);
                    if (ck != cachedChunkKey) {
                        cachedChunk = world.getChunkSource().getChunkNow(cx >> 4, cz >> 4);
                        cachedChunkKey = ck;
                    }
                    if (cachedChunk != null) {
                        mut.set(cx, y - 1, cz);
                        BlockState belowState = cachedChunk.getBlockState(mut);
                        if (!belowState.isAir() && !TreeSpeciesCache.isLog(belowState)) {
                            groundContacts++;
                            supportedCorners++;
                        }
                    }
                }

                if (y > lowestY && (supportedCorners < 4 || groundContacts == 0)) {
                    continue;
                }
                if (groundContacts > bestGroundContacts) {
                    bestGroundContacts = groundContacts;
                    bestSquare = new long[]{c0, c1, c2, c3};
                    if (groundContacts == 4) break;
                }
            }

            if (bestSquare != null) {
                return bestSquare;
            }
        }

        return new long[]{findLowestGroundedLog(world, s, logQueue, logCount, lowestLogLong)};
    }

    /** Finds the lowest log in {@code logQueue} resting directly on natural soil (prevents drooping hillside branches from skipping replant). */
    private static long findLowestGroundedLog(
            ServerLevel world, ThreadScratch s, long[] logQueue, int logCount, long fallbackLowest
    ) {
        BlockPos.MutableBlockPos mut = s.mutA;
        LevelChunk cachedChunk = null;
        long cachedChunkKey = Long.MIN_VALUE;
        int minY = world.getMinY();
        int bestY = Integer.MAX_VALUE;
        long bestGrounded = Long.MIN_VALUE;

        for (int i = 0; i < logCount; i++) {
            long p = logQueue[i];
            int py = BlockPos.getY(p);
            if (py >= bestY || py <= minY) continue;
            int px = BlockPos.getX(p), pz = BlockPos.getZ(p);
            long ck = ChunkPos.pack(px >> 4, pz >> 4);
            if (ck != cachedChunkKey) {
                cachedChunk = world.getChunkSource().getChunkNow(px >> 4, pz >> 4);
                cachedChunkKey = ck;
            }
            if (cachedChunk != null) {
                mut.set(px, py - 1, pz);
                if (TreeSpeciesCache.isNaturalSoil(cachedChunk.getBlockState(mut))) {
                    bestY = py;
                    bestGrounded = p;
                }
            }
        }
        return bestGrounded != Long.MIN_VALUE ? bestGrounded : fallbackLowest;
    }

    private static boolean containsLong(long[] arr, int len, long target) {
        for (int i = 0; i < len; i++) {
            if (arr[i] == target) return true;
        }
        return false;
    }

    /**
     * Executes a slice of trunk logs plus free canopy/root blocks using direct chunk writes
     * (preserving waterlogged blocks in BOTH parts!), exterior-only {@code flags = 3} neighbor cascading,
     * batched mob navigation, and zero-entity in-memory drop/XP/sapling handling.
     *
     * @return packed primitive {@code (logsBroken << 1) | (stoppedEarly ? 1 : 0)} (zero allocation).
     */
    private static int executeTreeSlice(
            ServerLevel world,
            ServerPlayer player,
            Block primaryBlock,
            int speciesId,
            boolean isTrunk,
            boolean damagePerBlock,
            boolean chargeSingleDurability,
            boolean playBreakEffects,
            ItemStack frozenCanopyTool,
            long[] logBlocks, int logFrom, int logTo,
            long[] freeBlocks, int freeFrom, int freeTo,
            boolean attemptReplantAfterSlice,
            boolean preferAzaleaReplant,
            long[] replantPositions
    ) {
        int logSliceLen = Math.max(0, logTo - logFrom);
        int freeSliceLen = (freeBlocks != null) ? Math.max(0, freeTo - freeFrom) : 0;
        int totalSliceLen = logSliceLen + freeSliceLen;
        if (totalSliceLen <= 0) {
            return 0;
        }

        ThreadScratch s = SCRATCH.get();
        TreeBatchState batch = BATCH_STATE.get();
        LongOpenHashSet minedSet = null;
        LongOpenHashSet exteriorNotified = null;
        ArrayList<ItemStack> pendingDrops = null;
        Reference2IntOpenHashMap<Block> extraStats = null;
        boolean capturingXp = false;
        boolean suppressingNav = false;
        boolean stoppedEarly = false;
        int logsBroken = 0;

        try {
            TreeMinerConfig cfg = TreeMinerConfig.get();
            ItemStack mainHand = player.getMainHandItem();
            ItemStack canopyTool = (frozenCanopyTool != null && !frozenCanopyTool.isEmpty()) ? frozenCanopyTool : mainHand;
            boolean isCreative = player.isCreative();
            ItemStack leafLootTool = isCreative ? canopyTool : prepareLeafLootTool(canopyTool, cfg.stripSilkTouchOnLeaves);
            boolean isDamageable = !isCreative && mainHand.isDamageableItem();
            boolean preventToolBreak = cfg.preventToolBreak;
            boolean fireBreakEvents = cfg.fireBreakEventsPerBlock;
            int maxDamage = isDamageable ? mainHand.getMaxDamage() : 0;
            int durabilityReserve = isDamageable ? cfg.effectiveDurabilityReserve(maxDamage) : 0;

            boolean useTwoPhase = totalSliceLen >= TWO_PHASE_BREAK_THRESHOLD;
            if (useTwoPhase) {
                minedSet = s.minedSet;
                minedSet.clear();
            }
            if (!isCreative) {
                pendingDrops = s.pendingDrops;
                pendingDrops.clear();
                batch.xpCaptureLevel = world;
                batch.capturedXp = 0L;
                activeXpCaptureLevel = world;
                capturingXp = true;
            }
            if (totalSliceLen >= NAV_BATCH_THRESHOLD) {
                batch.navSuppressLevel = world;
                activeNavSuppressLevel = world;
                suppressingNav = true;
            }

            int safeBudget = isDamageable ? (maxDamage - mainHand.getDamageValue() - durabilityReserve) : 0;
            boolean batchDurability = isDamageable && damagePerBlock && safeBudget >= logSliceLen && player.getLuck() <= 0.0F;
            boolean useDirectChunkWrite = useTwoPhase && suppressingNav;
            ServerLevelAccess fastLevel = (ServerLevelAccess) world;
            BlockPos.MutableBlockPos breakMut = s.mutA;

            LevelChunk dropChunk = null;
            boolean dropChunkTicking = false;
            long dropChunkPos = Long.MIN_VALUE;
            BlockState airState = Blocks.AIR.defaultBlockState();
            int setFlags = useTwoPhase ? (2 | 16) : 3;

            int primaryMinedCount = 0;
            int directLogsForBatchDurability = 0;
            int totalMinedCount = 0;
            boolean chargedByDestroyBlock = false;
            boolean anyFluidReplaced = false;

            long firstPosLong = (logSliceLen > 0) ? logBlocks[logFrom] : freeBlocks[freeFrom];
            int startX = BlockPos.getX(firstPosLong);
            int startY = BlockPos.getY(firstPosLong);
            int startZ = BlockPos.getZ(firstPosLong);
            int farX = startX, farY = startY, farZ = startZ;
            int farDistSqr = 0;
            BlockState firstTrunkState = null;

            // --- Part A: Break trunk logs (costs durability per config) ---
            for (int i = logFrom; i < logTo; i++) {
                if (isDamageable && damagePerBlock && !batchDurability) {
                    if (mainHand.isEmpty() || player.getMainHandItem() != mainHand) {
                        stoppedEarly = true;
                        break;
                    }
                    if (preventToolBreak && mainHand.getDamageValue() >= maxDamage - durabilityReserve) {
                        stoppedEarly = true;
                        break;
                    }
                }

                long posLong = logBlocks[i];
                int x = BlockPos.getX(posLong);
                int y = BlockPos.getY(posLong);
                int z = BlockPos.getZ(posLong);
                breakMut.set(x, y, z);

                int chunkX = x >> 4;
                int chunkZ = z >> 4;
                long chunkKey = ChunkPos.pack(chunkX, chunkZ);
                if (chunkKey != dropChunkPos) {
                    dropChunk = world.getChunkSource().getChunkNow(chunkX, chunkZ);
                    dropChunkPos = chunkKey;
                    FullChunkStatus status = dropChunk != null ? dropChunk.getFullStatus() : null;
                    dropChunkTicking = status != null && status.isOrAfter(FullChunkStatus.BLOCK_TICKING);
                }

                BlockState state = dropChunk != null ? dropChunk.getBlockState(breakMut) : world.getBlockState(breakMut);
                if (state.isAir()) continue;
                if (fireBreakEvents && !PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world, player, breakMut.immutable(), state, null)) {
                    continue;
                }
                Block actualBlock = state.getBlock();
                if (firstTrunkState == null) firstTrunkState = state;

                if (state.hasBlockEntity()) {
                    if (player.gameMode.destroyBlock(breakMut.immutable())) {
                        logsBroken++;
                        totalMinedCount++;
                        chargedByDestroyBlock = true;
                    }
                    continue;
                }

                if (!isCreative) {
                    List<ItemStack> drops = Block.getDrops(state, world, breakMut, null, player, mainHand);
                    for (int d = 0; d < drops.size(); d++) {
                        accumulateDrop(pendingDrops, drops.get(d));
                    }
                    state.spawnAfterBreak(world, breakMut, mainHand, true, player);

                    if (isDamageable && damagePerBlock && !batchDurability) {
                        mainHand.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                    }
                }

                FluidState fluidState = state.getFluidState();
                BlockState replaceState;
                if (fluidState.isEmpty()) {
                    replaceState = airState;
                } else {
                    replaceState = fluidState.createLegacyBlock();
                    anyFluidReplaced = true;
                }
                if (useDirectChunkWrite && dropChunk != null) {
                    BlockState prev = dropChunk.setBlockState(breakMut, replaceState, setFlags);
                    if (prev != null) {
                        fastLevel.treeminer$fastNotifyBlockCleared(
                                breakMut, prev, replaceState, dropChunkTicking, TreeSpeciesCache.mayBePoi(actualBlock)
                        );
                    }
                } else {
                    world.setBlock(breakMut.immutable(), replaceState, setFlags);
                }
                if (minedSet != null) minedSet.add(posLong);

                if (suppressingNav) {
                    int ddx = x - startX, ddy = y - startY, ddz = z - startZ;
                    int d2 = ddx * ddx + ddy * ddy + ddz * ddz;
                    if (d2 > farDistSqr) {
                        farDistSqr = d2;
                        farX = x; farY = y; farZ = z;
                    }
                }

                logsBroken++;
                directLogsForBatchDurability++;
                totalMinedCount++;
                if (actualBlock == primaryBlock) {
                    primaryMinedCount++;
                } else {
                    if (extraStats == null) {
                        extraStats = s.extraStats;
                        extraStats.clear();
                    }
                    extraStats.addTo(actualBlock, 1);
                }
            }

            // --- Part B: Break owned leaves, shroomlights, mushroom caps & mangrove roots (0 durability!) ---
            int canopyBurstStride = freeSliceLen > 0 ? Math.max(1, freeSliceLen / MAX_CANOPY_EFFECT_BURSTS) : 1;
            long[] canopyBurstPos = s.canopyBurstPos;
            int[] canopyBurstStateId = s.canopyBurstStateId;
            int canopyBurstCount = 0;

            if (!stoppedEarly && freeSliceLen > 0) {
                for (int i = freeFrom; i < freeTo; i++) {
                    long posLong = freeBlocks[i];
                    int x = BlockPos.getX(posLong);
                    int y = BlockPos.getY(posLong);
                    int z = BlockPos.getZ(posLong);
                    breakMut.set(x, y, z);

                    int chunkX = x >> 4;
                    int chunkZ = z >> 4;
                    long chunkKey = ChunkPos.pack(chunkX, chunkZ);
                    if (chunkKey != dropChunkPos) {
                        dropChunk = world.getChunkSource().getChunkNow(chunkX, chunkZ);
                        dropChunkPos = chunkKey;
                        FullChunkStatus status = dropChunk != null ? dropChunk.getFullStatus() : null;
                        dropChunkTicking = status != null && status.isOrAfter(FullChunkStatus.BLOCK_TICKING);
                    }

                    BlockState state = dropChunk != null ? dropChunk.getBlockState(breakMut) : world.getBlockState(breakMut);
                    if (state.isAir()) continue;
                    if (fireBreakEvents && !PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world, player, breakMut.immutable(), state, null)) {
                        continue;
                    }
                    Block actualBlock = state.getBlock();

                    if (playBreakEffects && canopyBurstCount < MAX_CANOPY_EFFECT_BURSTS
                            && ((i - freeFrom) % canopyBurstStride == 0)) {
                        canopyBurstPos[canopyBurstCount] = posLong;
                        canopyBurstStateId[canopyBurstCount] = Block.getId(state);
                        canopyBurstCount++;
                    }

                    if (!isCreative) {
                        List<ItemStack> drops = Block.getDrops(state, world, breakMut, null, player, leafLootTool);
                        for (int d = 0; d < drops.size(); d++) {
                            accumulateDrop(pendingDrops, drops.get(d));
                        }
                        state.spawnAfterBreak(world, breakMut, leafLootTool, true, player);
                    }

                    // Preserve waterlogged fluids (Mangrove roots & waterlogged leaves leave water, never air pockets!)
                    FluidState fluidState = state.getFluidState();
                    BlockState replaceState;
                    if (fluidState.isEmpty()) {
                        replaceState = airState;
                    } else {
                        replaceState = fluidState.createLegacyBlock();
                        anyFluidReplaced = true;
                    }
                    if (useDirectChunkWrite && dropChunk != null) {
                        BlockState prev = dropChunk.setBlockState(breakMut, replaceState, setFlags);
                        if (prev != null) {
                            fastLevel.treeminer$fastNotifyBlockCleared(
                                    breakMut, prev, replaceState, dropChunkTicking, TreeSpeciesCache.mayBePoi(actualBlock)
                            );
                        }
                    } else {
                        world.setBlock(breakMut.immutable(), replaceState, setFlags);
                    }
                    if (minedSet != null) minedSet.add(posLong);

                    if (suppressingNav) {
                        int ddx = x - startX, ddy = y - startY, ddz = z - startZ;
                        int d2 = ddx * ddx + ddy * ddy + ddz * ddz;
                        if (d2 > farDistSqr) {
                            farDistSqr = d2;
                            farX = x; farY = y; farZ = z;
                        }
                    }

                    totalMinedCount++;
                    if (extraStats == null) {
                        extraStats = s.extraStats;
                        extraStats.clear();
                    }
                    extraStats.addTo(actualBlock, 1);
                }
            }

            if (suppressingNav) {
                batch.navSuppressLevel = null;
                activeNavSuppressLevel = null;
                suppressingNav = false;
                if (totalMinedCount > 0) {
                    BlockState oldDefault = primaryBlock.defaultBlockState();
                    world.sendBlockUpdated(new BlockPos(startX, startY, startZ), oldDefault, airState, 2);
                    if (farDistSqr > 16) {
                        world.sendBlockUpdated(new BlockPos(farX, farY, farZ), oldDefault, airState, 2);
                    }
                }
            }

            // Phase 2: Exterior non-air cardinal neighbor updates with flags = 3 (Block.UPDATE_ALL) so
            // hanging vines, pale hanging moss, weeping vines, cocoa beans, snow & water cascade completely!
            if (minedSet != null && !minedSet.isEmpty()) {
                exteriorNotified = s.exteriorNotified;
                exteriorNotified.clear();
                BlockPos.MutableBlockPos p2Mut = s.mutB;
                LevelChunk p2Chunk = dropChunk;
                int p2CX = (dropChunk != null && dropChunkPos != Long.MIN_VALUE) ? ChunkPos.getX(dropChunkPos) : Integer.MIN_VALUE;
                int p2CZ = (dropChunk != null && dropChunkPos != Long.MIN_VALUE) ? ChunkPos.getZ(dropChunkPos) : Integer.MIN_VALUE;
                int minY = world.getMinY();
                int maxY = world.getMaxY();

                var it = minedSet.iterator();
                while (it.hasNext()) {
                    long posLong = it.nextLong();
                    int x = BlockPos.getX(posLong);
                    int y = BlockPos.getY(posLong);
                    int z = BlockPos.getZ(posLong);
                    BlockPos minedPos = null;
                    BlockState minedNewState = anyFluidReplaced ? null : airState;
                    for (int d = 0; d < CARDINAL_DIRS.length; d++) {
                        Direction dir = CARDINAL_DIRS[d];
                        int nx = x + dir.getStepX();
                        int ny = y + dir.getStepY();
                        int nz = z + dir.getStepZ();
                        if (ny < minY || ny >= maxY) continue;
                        long nLong = BlockPos.asLong(nx, ny, nz);
                        if (minedSet.contains(nLong)) continue;

                        int ncx = nx >> 4;
                        int ncz = nz >> 4;
                        if (ncx != p2CX || ncz != p2CZ) {
                            p2Chunk = world.getChunkSource().getChunkNow(ncx, ncz);
                            p2CX = ncx;
                            p2CZ = ncz;
                        }
                        if (p2Chunk == null) continue;
                        p2Mut.set(nx, ny, nz);
                        if (p2Chunk.getBlockState(p2Mut).isAir()) continue;

                        if (minedPos == null) {
                            minedPos = new BlockPos(x, y, z);
                            if (minedNewState == null) {
                                int mcx = x >> 4, mcz = z >> 4;
                                LevelChunk mChunk = (mcx == p2CX && mcz == p2CZ)
                                        ? p2Chunk
                                        : world.getChunkSource().getChunkNow(mcx, mcz);
                                minedNewState = (mChunk != null) ? mChunk.getBlockState(minedPos) : airState;
                            }
                        }
                        BlockPos neighborPos = new BlockPos(nx, ny, nz);
                        if (exteriorNotified.add(nLong)) {
                            world.neighborChanged(neighborPos, primaryBlock, null);
                        }
                        world.neighborShapeChanged(dir.getOpposite(), neighborPos, minedPos, minedNewState, 3, 511);
                    }
                }
            }

            long capturedXp = 0L;
            if (capturingXp) {
                capturedXp = batch.capturedXp;
                batch.xpCaptureLevel = null;
                batch.capturedXp = 0L;
                activeXpCaptureLevel = null;
                capturingXp = false;
            }

            if (attemptReplantAfterSlice && !stoppedEarly && replantPositions != null && replantPositions.length > 0) {
                tryAutoReplant(world, player, pendingDrops, replantPositions, speciesId, preferAzaleaReplant);
            }

            if (totalMinedCount > 0) {
                if (!isCreative) {
                    flushDropsToPlayer(player, pendingDrops);
                    if (primaryMinedCount > 0) {
                        player.awardStat(Stats.BLOCK_MINED.get(primaryBlock), primaryMinedCount);
                    }
                    if (extraStats != null) {
                        for (Reference2IntMap.Entry<Block> e : extraStats.reference2IntEntrySet()) {
                            player.awardStat(Stats.BLOCK_MINED.get(e.getKey()), e.getIntValue());
                        }
                    }
                    player.causeFoodExhaustion(0.005F * Math.max(1, logsBroken));
                    if (batchDurability && directLogsForBatchDurability > 0 && !mainHand.isEmpty() && player.getMainHandItem() == mainHand) {
                        mainHand.hurtAndBreak(directLogsForBatchDurability, player, EquipmentSlot.MAINHAND);
                    } else if (chargeSingleDurability && !chargedByDestroyBlock && isDamageable && !damagePerBlock && logsBroken > 0 && !mainHand.isEmpty() && player.getMainHandItem() == mainHand) {
                        mainHand.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                    }
                }

                if (playBreakEffects) {
                    BlockState trunkVis = firstTrunkState != null ? firstTrunkState : primaryBlock.defaultBlockState();
                    world.levelEvent(2001, new BlockPos(startX, startY, startZ), Block.getId(trunkVis));
                    for (int b = 0; b < canopyBurstCount; b++) {
                        world.levelEvent(2001, BlockPos.of(canopyBurstPos[b]), canopyBurstStateId[b]);
                    }
                }

                if (!isCreative && capturedXp > 0L) {
                    spawnCapturedXp(world, player, capturedXp);
                }
            }

            return (logsBroken << 1) | (stoppedEarly ? 1 : 0);
        } finally {
            if (capturingXp) {
                batch.xpCaptureLevel = null;
                batch.capturedXp = 0L;
                activeXpCaptureLevel = null;
            }
            if (suppressingNav) {
                batch.navSuppressLevel = null;
                activeNavSuppressLevel = null;
            }
            if (minedSet != null) {
                boolean big = minedSet.size() > 256;
                minedSet.clear();
                if (big) minedSet.trim(128);
            }
            if (exteriorNotified != null) {
                boolean big = exteriorNotified.size() > 256;
                exteriorNotified.clear();
                if (big) exteriorNotified.trim(128);
            }
            if (pendingDrops != null) pendingDrops.clear();
            if (extraStats != null) extraStats.clear();
        }
    }

    private static void accumulateDrop(List<ItemStack> pending, ItemStack incoming) {
        if (incoming.isEmpty()) return;
        int maxStack = incoming.getMaxStackSize();
        if (maxStack > 1) {
            for (int i = pending.size() - 1; i >= 0; i--) {
                ItemStack existing = pending.get(i);
                int space = existing.getMaxStackSize() - existing.getCount();
                if (space > 0 && ItemStack.isSameItemSameComponents(existing, incoming)) {
                    int move = Math.min(space, incoming.getCount());
                    existing.grow(move);
                    incoming.shrink(move);
                    if (incoming.isEmpty()) return;
                }
            }
        }
        if (!incoming.isEmpty()) {
            pending.add(incoming);
        }
    }

    private static void flushDropsToPlayer(ServerPlayer player, List<ItemStack> pending) {
        if (pending == null) return;
        for (int i = 0; i < pending.size(); i++) {
            ItemStack stack = pending.get(i);
            if (stack.isEmpty()) continue;
            if (!player.getInventory().add(stack) && !stack.isEmpty()) {
                ItemEntity dropEntity = player.drop(stack, false, Prediction.SERVER_ONLY);
                if (dropEntity != null) {
                    dropEntity.setNoPickUpDelay();
                    dropEntity.setTarget(player.getUUID());
                    dropEntity.setPos(player.getX(), player.getY(), player.getZ());
                    dropEntity.setDeltaMovement(0, 0, 0);
                }
            }
        }
    }

    private static void spawnCapturedXp(ServerLevel world, ServerPlayer player, long totalXp) {
        Vec3 playerPos = player.position();
        long remaining = totalXp;
        while (remaining > 0L) {
            int chunk = (int) Math.min(Short.MAX_VALUE, remaining);
            remaining -= chunk;
            ExperienceOrb orb = new ExperienceOrb(world, playerPos, Vec3.ZERO, chunk);
            world.addFreshEntity(orb);
        }
    }

    private static void tryAutoReplant(
            ServerLevel world,
            ServerPlayer player,
            List<ItemStack> pendingDrops,
            long[] replantPositions,
            int speciesId,
            boolean preferAzalea
    ) {
        boolean isGiantReplant = replantPositions.length == 4;
        if (!isGiantReplant && TreeSpeciesCache.requiresGiant2x2(speciesId)) {
            return;
        }

        Inventory inv = player.getInventory();
        boolean azaleaMode = false;
        ItemStack sampleSapling = null;
        if (preferAzalea) {
            sampleSapling = findFirstMatchingSapling(pendingDrops, inv, speciesId, true);
            if (sampleSapling != null) {
                azaleaMode = true;
            }
        }
        if (sampleSapling == null) {
            sampleSapling = findFirstMatchingSapling(pendingDrops, inv, speciesId, false);
        }
        if (sampleSapling == null || !(sampleSapling.getItem() instanceof BlockItem sampleBlockItem)) {
            return;
        }

        BlockState baseSampleState = sampleBlockItem.getBlock().defaultBlockState();
        boolean supportsWaterlogged = baseSampleState.hasProperty(BlockStateProperties.WATERLOGGED);
        BlockPos.MutableBlockPos checkMut = SCRATCH.get().mutA;

        long[] targetPositions = replantPositions;
        long firstValidCorner = Long.MIN_VALUE;
        boolean allValid = true;
        for (long replantLong : replantPositions) {
            checkMut.set(BlockPos.getX(replantLong), BlockPos.getY(replantLong), BlockPos.getZ(replantLong));
            BlockState existing = world.getBlockState(checkMut);
            BlockState candidateState = resolvePlantState(baseSampleState, supportsWaterlogged, existing);
            if (candidateState == null || !candidateState.canSurvive(world, checkMut)) {
                allValid = false;
            } else if (firstValidCorner == Long.MIN_VALUE) {
                firstValidCorner = replantLong;
            }
        }
        if (!allValid) {
            // Stepped-cliff fallback: Spruce/Jungle can grow as 1x1 when a cliff step prevents a flat 2x2 square;
            // Dark Oak / Pale Oak strictly require 2x2 and abort safely.
            if (isGiantReplant && !TreeSpeciesCache.requiresGiant2x2(speciesId) && firstValidCorner != Long.MIN_VALUE) {
                targetPositions = new long[]{firstValidCorner};
                isGiantReplant = false;
            } else {
                return;
            }
        }

        int required = targetPositions.length;
        int available = countMatchingSaplings(pendingDrops, inv, speciesId, azaleaMode);
        if (available < required) {
            if (isGiantReplant && available > 0) {
                player.sendOverlayMessage(Component.literal(
                        "§eTree Miner: Need 4 saplings to replant 2x2 tree (found " + available + ")."
                ));
            }
            return;
        }

        for (long replantLong : targetPositions) {
            BlockPos rp = BlockPos.of(replantLong);
            ItemStack saplingToPlant = takeMatchingSapling(pendingDrops, inv, speciesId, azaleaMode);
            if (saplingToPlant == null) break;

            boolean planted = false;
            if (saplingToPlant.getItem() instanceof BlockItem blockItem) {
                BlockState rawState = blockItem.getBlock().defaultBlockState();
                BlockState plantState = resolvePlantState(rawState, rawState.hasProperty(BlockStateProperties.WATERLOGGED), world.getBlockState(rp));
                if (plantState != null && plantState.canSurvive(world, rp)) {
                    world.setBlock(rp, plantState, 3);
                    planted = true;
                }
            }
            if (!planted) {
                if (pendingDrops != null) {
                    accumulateDrop(pendingDrops, saplingToPlant);
                } else if (!inv.add(saplingToPlant)) {
                    ItemEntity refund = new ItemEntity(world, player.getX(), player.getY(), player.getZ(), saplingToPlant);
                    world.addFreshEntity(refund);
                }
            }
        }
    }

    /**
     * Supports air, non-fluid replaceable ground clutter (snow layers, leaf litter, short grass, pink petals),
     * and water source blocks for waterlogged propagules (e.g. Mangrove Swamps).
     */
    private static BlockState resolvePlantState(BlockState defaultState, boolean supportsWaterlogged, BlockState existing) {
        if (existing.isAir() || (existing.canBeReplaced() && existing.getFluidState().isEmpty())) {
            return supportsWaterlogged ? defaultState.setValue(BlockStateProperties.WATERLOGGED, false) : defaultState;
        }
        if (supportsWaterlogged) {
            FluidState fluid = existing.getFluidState();
            if (fluid.isSource() && fluid.is(FluidTags.WATER)) {
                return defaultState.setValue(BlockStateProperties.WATERLOGGED, true);
            }
        }
        return null;
    }

    private static ItemStack findFirstMatchingSapling(List<ItemStack> pending, Inventory inv, int speciesId, boolean azaleaOnly) {
        if (pending != null) {
            for (int i = 0; i < pending.size(); i++) {
                ItemStack stack = pending.get(i);
                if (TreeSpeciesCache.isSaplingOf(stack, speciesId, azaleaOnly)) return stack;
            }
        }
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack invStack = inv.getItem(i);
            if (TreeSpeciesCache.isSaplingOf(invStack, speciesId, azaleaOnly)) return invStack;
        }
        return null;
    }

    private static int countMatchingSaplings(List<ItemStack> pending, Inventory inv, int speciesId, boolean azaleaOnly) {
        int total = 0;
        if (pending != null) {
            for (int i = 0; i < pending.size(); i++) {
                ItemStack stack = pending.get(i);
                if (TreeSpeciesCache.isSaplingOf(stack, speciesId, azaleaOnly)) {
                    total += stack.getCount();
                }
            }
        }
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack invStack = inv.getItem(i);
            if (TreeSpeciesCache.isSaplingOf(invStack, speciesId, azaleaOnly)) {
                total += invStack.getCount();
            }
        }
        return total;
    }

    private static ItemStack takeMatchingSapling(List<ItemStack> pending, Inventory inv, int speciesId, boolean azaleaOnly) {
        if (pending != null) {
            for (int i = 0; i < pending.size(); i++) {
                ItemStack stack = pending.get(i);
                if (TreeSpeciesCache.isSaplingOf(stack, speciesId, azaleaOnly)) {
                    ItemStack one = stack.copyWithCount(1);
                    stack.shrink(1);
                    return one;
                }
            }
        }
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack invStack = inv.getItem(i);
            if (TreeSpeciesCache.isSaplingOf(invStack, speciesId, azaleaOnly)) {
                ItemStack one = invStack.copyWithCount(1);
                invStack.shrink(1);
                return one;
            }
        }
        return null;
    }
}
