package com.veinminer;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Prediction;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

public class VeinMiningLogic {
    private static final ThreadLocal<Boolean> IS_MINING = ThreadLocal.withInitial(() -> false);
    private static final String MAGNET_TAG_PREFIX = "veinminer_magnet:";
    private static final int PENDING_RELOAD_MAX_TICKS = 60;
    private static final int TWO_PHASE_BREAK_THRESHOLD = 6;
    private static final int NAV_BATCH_THRESHOLD = 8;
    /** Maximum blocks broken synchronously in a single server tick; larger veins/shapes automatically stream at 192 blocks/tick. */
    private static final int MAX_INSTANT_BATCH_BLOCKS = 192;

    private static final class VeinBatchState {
        ServerLevel xpCaptureLevel;
        long capturedXp;
        ServerLevel navSuppressLevel;
    }

    private static final ThreadLocal<VeinBatchState> BATCH_STATE = ThreadLocal.withInitial(VeinBatchState::new);
    // Single-cycle static fast-paths so normal gameplay outside VeinMiner skips ThreadLocal.get() completely
    private static volatile ServerLevel activeXpCaptureLevel = null;
    private static volatile ServerLevel activeNavSuppressLevel = null;

    /** Called from {@link com.veinminer.mixin.ExperienceOrbMixin} to capture vein-mined XP without spawning intermediate orbs. */
    public static boolean tryCaptureVeinXp(ServerLevel level, int amount) {
        if (activeXpCaptureLevel != level) {
            return false;
        }
        VeinBatchState batch = BATCH_STATE.get();
        if (batch.xpCaptureLevel != level) {
            return false;
        }
        if (amount > 0) {
            batch.capturedXp += amount;
        }
        return true;
    }

    /** Called from {@link com.veinminer.mixin.ServerLevelMixin} to batch mob-navigation scans on large veins. */
    public static boolean isSuppressingBlockUpdateNavigation(ServerLevel level) {
        if (activeNavSuppressLevel != level) {
            return false;
        }
        return BATCH_STATE.get().navSuppressLevel == level;
    }

    private static class BlockMiningData {
        final boolean disabled;
        final int limit;
        final int autoMineLimit;
        final boolean isOre;
        final boolean damagePerBlock;
        final boolean mayBePoi;

        BlockMiningData(boolean disabled, int limit, int autoMineLimit, boolean isOre, boolean damagePerBlock, boolean mayBePoi) {
            this.disabled = disabled;
            this.limit = limit;
            this.autoMineLimit = autoMineLimit;
            this.isOre = isOre;
            this.damagePerBlock = damagePerBlock;
            this.mayBePoi = mayBePoi;
        }
    }

    // CPU Optimization: Right-sized O(1) Array Config Cache (grows dynamically if modded blocks exceed initial size)
    private static BlockMiningData[] FAST_CONFIG_CACHE = new BlockMiningData[0];

    // Zero-cost Block-Group Linking lookup: maps block registry ID -> positive groupId (0 = standalone)
    private static int[] BLOCK_GROUP_ID = new int[0];
    private static Block[][] GROUP_BLOCKS = new Block[0][];
    private static boolean blockGroupTableBuilt = false;

    // Per-player active mining shape (allows multiplayer players to pick independent shapes/depths)
    private static final class PlayerShapePref {
        String shapeId;
        int tunnelDepth;

        PlayerShapePref(String shapeId, int tunnelDepth) {
            this.shapeId = shapeId;
            this.tunnelDepth = tunnelDepth;
        }
    }

    private static final Map<UUID, PlayerShapePref> playerShapePrefs = new HashMap<>();

    // Per-player optional custom activation keybind state (sent only on edge transitions)
    private static final class ActivationState {
        boolean bound;
        boolean down;
    }

    private static final Map<UUID, ActivationState> playerActivationStates = new HashMap<>();
    // One-shot /veinminer force bypass set (auto-cleared immediately after next block break)
    private static final Set<UUID> forceBypassPlayers = new HashSet<>();

    // Cross-mod common item & block tags (Fabric c:*, Forge forge:*, FTB Ultimine compat)
    private static final TagKey<Item> C_PICKAXES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/pickaxes"));
    private static final TagKey<Item> C_PICKAXES_ALT = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "pickaxes"));
    private static final TagKey<Item> FORGE_PICKAXES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("forge", "tools/pickaxes"));
    private static final TagKey<Item> C_SHOVELS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/shovels"));
    private static final TagKey<Item> C_AXES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/axes"));
    private static final TagKey<Item> C_HOES = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/hoes"));
    private static final TagKey<Item> C_MINING_TOOLS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "tools/mining_tool"));
    private static final TagKey<Item> FTB_INCLUDED_TOOLS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("ftbultimine", "included_tools"));
    private static final TagKey<Block> C_ORES = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("c", "ores"));
    private static final TagKey<Block> FORGE_ORES = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("forge", "ores"));

    // O(1) cached tool classification bitmask per Item: bit 0=pickaxe, 1=shovel, 2=axe, 3=hoe, 4=anyDiggingTool
    private static final int TOOL_PICKAXE = 1;
    private static final int TOOL_SHOVEL = 2;
    private static final int TOOL_AXE = 4;
    private static final int TOOL_HOE = 8;
    private static final int TOOL_DIGGING = 16;
    private static final IdentityHashMap<Item, Integer> TOOL_FLAGS_CACHE = new IdentityHashMap<>(128);

    // O(1) cached crop-maturity metadata (zero streams, covers all vanilla & modded ageable crops)
    private static final class CropAgeMeta {
        final IntegerProperty prop;
        final int maxAge;

        CropAgeMeta(IntegerProperty prop, int maxAge) {
            this.prop = prop;
            this.maxAge = maxAge;
        }
    }

    private static final CropAgeMeta NO_CROP_AGE = new CropAgeMeta(null, -1);
    private static final IdentityHashMap<Block, CropAgeMeta> CROP_AGE_CACHE = new IdentityHashMap<>(128);

    // 16 standard dye color prefixes for optional zero-cost automatic dyed-block family grouping
    private static final String[] DYE_PREFIXES = {
            "white_", "orange_", "magenta_", "light_blue_", "yellow_", "lime_", "pink_", "gray_",
            "light_gray_", "cyan_", "purple_", "blue_", "brown_", "green_", "red_", "black_"
    };

    private static int getToolFlags(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        Item item = stack.getItem();
        Integer cached = TOOL_FLAGS_CACHE.get(item);
        if (cached != null) return cached;

        int flags = 0;
        String path = BuiltInRegistries.ITEM.getKey(item).getPath().toLowerCase(Locale.ROOT);
        boolean isMultitool = path.endsWith("_paxel") || path.endsWith("_aiot")
                || path.endsWith("_multitool") || path.endsWith("_multi_tool")
                || path.endsWith("_mattock");
        boolean isHammer = path.endsWith("_hammer") || path.endsWith("_pickaxe");
        boolean isExcavator = path.endsWith("_excavator") || path.endsWith("_shovel");
        boolean isAxeLike = path.endsWith("_lumber_axe") || path.endsWith("_battleaxe") || path.endsWith("_axe");
        boolean isHoeLike = path.endsWith("_hoe") || path.endsWith("_scythe");

        if (stack.is(ItemTags.PICKAXES) || stack.is(C_PICKAXES) || stack.is(C_PICKAXES_ALT)
                || stack.is(FORGE_PICKAXES) || stack.is(C_MINING_TOOLS) || isMultitool || isHammer) {
            flags |= TOOL_PICKAXE | TOOL_DIGGING;
        }
        if (stack.is(ItemTags.SHOVELS) || stack.is(C_SHOVELS) || isMultitool || isExcavator) {
            flags |= TOOL_SHOVEL | TOOL_DIGGING;
        }
        if (stack.is(ItemTags.AXES) || stack.is(C_AXES) || isMultitool || isAxeLike) {
            flags |= TOOL_AXE | TOOL_DIGGING;
        }
        if (stack.is(ItemTags.HOES) || stack.is(C_HOES) || isMultitool || isHoeLike) {
            flags |= TOOL_HOE | TOOL_DIGGING;
        }
        if (stack.is(FTB_INCLUDED_TOOLS)) {
            flags |= TOOL_DIGGING;
        }
        TOOL_FLAGS_CACHE.put(item, flags);
        return flags;
    }

    public static boolean isValidPickaxe(ItemStack stack) {
        return (getToolFlags(stack) & TOOL_PICKAXE) != 0;
    }

    public static boolean isValidDiggingTool(ItemStack stack) {
        return (getToolFlags(stack) & TOOL_DIGGING) != 0;
    }

    public static boolean isValidAxeTool(ItemStack stack) {
        return (getToolFlags(stack) & TOOL_AXE) != 0;
    }

    public static boolean isMassRightClickTool(ItemStack stack) {
        int flags = getToolFlags(stack);
        // Hoe, Axe, or Shovel (exclude pure pickaxes so Shift+Right-Click Pickaxe keeps opening config GUI)
        return (flags & (TOOL_HOE | TOOL_AXE | TOOL_SHOVEL)) != 0;
    }

    private static CropAgeMeta getCropAgeMeta(Block block) {
        CropAgeMeta meta = CROP_AGE_CACHE.get(block);
        if (meta != null) return meta;
        CropAgeMeta found = NO_CROP_AGE;
        for (Property<?> p : block.getStateDefinition().getProperties()) {
            if (p instanceof IntegerProperty ip && "age".equals(ip.getName())) {
                int max = -1;
                for (int v : ip.getPossibleValues()) {
                    if (v > max) max = v;
                }
                if (max > 0) {
                    found = new CropAgeMeta(ip, max);
                    break;
                }
            }
        }
        CROP_AGE_CACHE.put(block, found);
        return found;
    }

    /** Returns 0 if block is not an ageable crop, 1 if mature (age==max), 2 if immature (age<max). */
    public static int getCropMaturityFilter(BlockState state) {
        if (state == null) return 0;
        CropAgeMeta meta = getCropAgeMeta(state.getBlock());
        if (meta == NO_CROP_AGE || meta.prop == null) return 0;
        return state.getValue(meta.prop) >= meta.maxAge ? 1 : 2;
    }

    /** O(1) maturity predicate used once per chunk-section palette entry when {@code distinguishGrownCrops} is enabled. */
    public static boolean matchesCropMaturity(BlockState state, int requiredFilter) {
        if (requiredFilter == 0 || state == null) return true;
        CropAgeMeta meta = getCropAgeMeta(state.getBlock());
        if (meta == NO_CROP_AGE || meta.prop == null) return false;
        boolean mature = state.getValue(meta.prop) >= meta.maxAge;
        return requiredFilter == 1 ? mature : !mature;
    }

    public static void setPlayerActivation(ServerPlayer player, boolean bound, boolean down) {
        if (player == null) return;
        ActivationState st = playerActivationStates.computeIfAbsent(player.getUUID(), k -> new ActivationState());
        st.bound = bound;
        st.down = down;
    }

    public static void clearPlayerActivation(UUID uuid) {
        playerActivationStates.remove(uuid);
        forceBypassPlayers.remove(uuid);
        VeinUndoAndTools.clearPlayer(uuid);
    }

    public static void armForceNextBreak(ServerPlayer player) {
        if (player != null) {
            forceBypassPlayers.add(player.getUUID());
        }
    }

    public static boolean consumeForceNextBreak(Player player) {
        return player != null && forceBypassPlayers.remove(player.getUUID());
    }

    /** Evaluates whether VeinMiner activation is currently held for {@code player}. */
    public static boolean isActivationActive(Player player) {
        if (player == null) return false;
        ActivationState st = playerActivationStates.get(player.getUUID());
        if (st != null && st.bound) {
            return st.down;
        }
        VeinMinerConfig.ActivationMode mode = VeinMinerConfig.get().activationMode;
        if (mode == null) mode = VeinMinerConfig.ActivationMode.SNEAK_ENABLE;
        return switch (mode) {
            case SNEAK_ENABLE -> player.isShiftKeyDown();
            case SNEAK_DISABLE -> !player.isShiftKeyDown();
            case ALWAYS -> true;
        };
    }

    public static void setPlayerShape(ServerPlayer player, String shapeId, int tunnelDepth) {
        if (player == null) return;
        VeinMinerConfig cfg = VeinMinerConfig.get();
        String validShape = (shapeId != null && (MiningShape.getBuiltIn(shapeId) != null || cfg.findCustomPattern(shapeId) != null))
                ? shapeId
                : MiningShape.SHAPELESS;
        int validDepth = VeinMinerConfig.clamp(tunnelDepth, MiningShape.MIN_TUNNEL_DEPTH, MiningShape.MAX_TUNNEL_DEPTH);
        PlayerShapePref pref = playerShapePrefs.get(player.getUUID());
        if (pref == null) {
            playerShapePrefs.put(player.getUUID(), new PlayerShapePref(validShape, validDepth));
        } else {
            pref.shapeId = validShape;
            pref.tunnelDepth = validDepth;
        }
    }

    public static void clearPlayerShape(UUID uuid) {
        playerShapePrefs.remove(uuid);
    }

    public static String getPlayerShapeId(ServerPlayer player) {
        PlayerShapePref pref = player != null ? playerShapePrefs.get(player.getUUID()) : null;
        if (pref != null) {
            VeinMinerConfig cfg = VeinMinerConfig.get();
            if (MiningShape.getBuiltIn(pref.shapeId) != null || cfg.findCustomPattern(pref.shapeId) != null) {
                return pref.shapeId;
            }
        }
        return VeinMinerConfig.get().activeMiningShape;
    }

    public static int getPlayerTunnelDepth(ServerPlayer player) {
        PlayerShapePref pref = player != null ? playerShapePrefs.get(player.getUUID()) : null;
        return pref != null ? pref.tunnelDepth : VeinMinerConfig.get().shapedTunnelDepth;
    }

    private static void ensureBlockGroupTableBuilt() {
        if (blockGroupTableBuilt) return;
        blockGroupTableBuilt = true;
        VeinMinerConfig cfg = VeinMinerConfig.get();
        boolean hasExplicitGroups = cfg.enableBlockGroups && cfg.blockGroups != null && !cfg.blockGroups.isEmpty();
        boolean hasDyedGroups = cfg.enableBlockGroups && cfg.groupDyedBlocks;
        if (!hasExplicitGroups && !hasDyedGroups) {
            BLOCK_GROUP_ID = new int[0];
            GROUP_BLOCKS = new Block[0][];
            return;
        }
        int regSize = BuiltInRegistries.BLOCK.size();
        int[] ids = new int[regSize + 256];
        List<Block[]> groups = new ArrayList<>();
        groups.add(new Block[0]); // groupId 0 = standalone
        int nextGroupId = 1;
        if (hasExplicitGroups) {
            for (List<String> group : cfg.blockGroups) {
                if (group == null || group.size() < 2) continue;
                List<Block> resolved = new ArrayList<>(group.size());
                for (String rawId : group) {
                    String norm = VeinMinerConfig.normalizeBlockId(rawId);
                    Identifier loc = Identifier.tryParse(norm);
                    if (loc != null && BuiltInRegistries.BLOCK.containsKey(loc)) {
                        Block b = BuiltInRegistries.BLOCK.get(loc).map(ref -> ref.value()).orElse(null);
                        if (b != null && !resolved.contains(b)) {
                            resolved.add(b);
                        }
                    }
                }
                if (resolved.size() >= 2) {
                    Block[] arr = resolved.toArray(new Block[0]);
                    for (Block b : arr) {
                        int bid = BuiltInRegistries.BLOCK.getId(b);
                        if (bid >= 0) {
                            if (bid >= ids.length) {
                                ids = Arrays.copyOf(ids, bid + 256);
                            }
                            ids[bid] = nextGroupId;
                        }
                    }
                    groups.add(arr);
                    nextGroupId++;
                }
            }
        }
        // Optional zero-BFS-cost 16-color dyed block family grouping (wool, concrete, terracotta, stained glass, etc.)
        if (hasDyedGroups) {
            Map<String, List<Block>> dyedFamilies = new HashMap<>();
            for (Identifier loc : BuiltInRegistries.BLOCK.keySet()) {
                String path = loc.getPath();
                String suffix = null;
                for (int p = 0; p < DYE_PREFIXES.length; p++) {
                    String pre = DYE_PREFIXES[p];
                    if (path.startsWith(pre) && path.length() > pre.length()) {
                        suffix = path.substring(pre.length());
                        break;
                    }
                }
                if (suffix == null) continue;
                Block b = BuiltInRegistries.BLOCK.get(loc).map(ref -> ref.value()).orElse(null);
                if (b == null) continue;
                int bid = BuiltInRegistries.BLOCK.getId(b);
                if (bid < 0) continue;
                if (bid < ids.length && ids[bid] != 0) continue; // Already belongs to explicit group
                dyedFamilies.computeIfAbsent(loc.getNamespace() + ":" + suffix, k -> new ArrayList<>(16)).add(b);
            }
            for (List<Block> family : dyedFamilies.values()) {
                if (family.size() < 2) continue;
                Block[] arr = family.toArray(new Block[0]);
                for (Block b : arr) {
                    int bid = BuiltInRegistries.BLOCK.getId(b);
                    if (bid >= ids.length) {
                        ids = Arrays.copyOf(ids, bid + 256);
                    }
                    ids[bid] = nextGroupId;
                }
                groups.add(arr);
                nextGroupId++;
            }
        }
        BLOCK_GROUP_ID = ids;
        GROUP_BLOCKS = groups.toArray(new Block[0][]);
    }

    /** O(1) lookup returning positive group ID if {@code block} belongs to an active block group, else 0. */
    public static int getBlockGroupId(Block block) {
        if (!blockGroupTableBuilt) {
            ensureBlockGroupTableBuilt();
        }
        int[] ids = BLOCK_GROUP_ID;
        if (ids.length == 0 || block == null) return 0;
        int bid = BuiltInRegistries.BLOCK.getId(block);
        return (bid >= 0 && bid < ids.length) ? ids[bid] : 0;
    }

    static Block[] getGroupBlocks(int groupId) {
        if (!blockGroupTableBuilt) {
            ensureBlockGroupTableBuilt();
        }
        return (groupId > 0 && groupId < GROUP_BLOCKS.length) ? GROUP_BLOCKS[groupId] : null;
    }

    /** Called by VeinMinerConfig when config changes, so command and GUI changes apply immediately. */
    public static void invalidateConfigCache() {
        Arrays.fill(FAST_CONFIG_CACHE, null);
        blockGroupTableBuilt = false;
    }

    // Reusable zero-allocation BFS & mining scratch buffers (shared safely with AutoMinerLogic)
    private static final ThreadLocal<long[]> BLOCKS_TO_BREAK_BUFFER =
            ThreadLocal.withInitial(() -> new long[Math.max(64, Math.min(256, VeinMinerConfig.get().maxVeinSize))]);
    private static final ThreadLocal<FastSectionScanner.SectionTargetLookup> BFS_SECTION_LOOKUP =
            ThreadLocal.withInitial(FastSectionScanner.SectionTargetLookup::new);
    private static final ThreadLocal<LongOpenHashSet> MINED_SET_BUFFER =
            ThreadLocal.withInitial(() -> new LongOpenHashSet(64));
    private static final ThreadLocal<LongOpenHashSet> EXTERIOR_NOTIFIED_BUFFER =
            ThreadLocal.withInitial(() -> new LongOpenHashSet(64));
    private static final ThreadLocal<ArrayList<ItemStack>> PENDING_DROPS_BUFFER =
            ThreadLocal.withInitial(() -> new ArrayList<>(16));
    private static final ThreadLocal<Reference2IntOpenHashMap<Block>> EXTRA_STATS_BUFFER =
            ThreadLocal.withInitial(() -> new Reference2IntOpenHashMap<>(8));
    private static final ThreadLocal<BlockPos.MutableBlockPos> PHASE1_MUTABLE =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final ThreadLocal<BlockPos.MutableBlockPos> PHASE2_MUTABLE =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    // 33^3 bit-tensor (~4.5 KB per thread — fits entirely in L1d cache) with dirty-word O(W) reset & overflow migration
    private static final int MAX_TENSOR_RADIUS = 16;
    private static final int TENSOR_DIM = MAX_TENSOR_RADIUS * 2 + 1;      // 33
    private static final int TENSOR_AREA = TENSOR_DIM * TENSOR_DIM;       // 1089
    private static final int TENSOR_VOLUME = TENSOR_AREA * TENSOR_DIM;    // 35937
    private static final int TENSOR_WORDS = (TENSOR_VOLUME >> 6) + 1;     // 562
    private static final ThreadLocal<long[]> VISITED_TENSOR =
            ThreadLocal.withInitial(() -> new long[TENSOR_WORDS]);
    private static final ThreadLocal<int[]> TENSOR_DIRTY_WORDS =
            ThreadLocal.withInitial(() -> new int[TENSOR_WORDS]);
    private static final int TENSOR_CENTER_INDEX =
            MAX_TENSOR_RADIUS + MAX_TENSOR_RADIUS * TENSOR_DIM + MAX_TENSOR_RADIUS * TENSOR_AREA;

    // Pre-computed 26-neighbor offsets (radius 1) + 98 shell-2 offsets (optional 1-block gap bridging)
    private static final int[] OFFSET_X = new int[26];
    private static final int[] OFFSET_Y = new int[26];
    private static final int[] OFFSET_Z = new int[26];
    private static final int[] OFFSET_TENSOR_INDEX = new int[26];

    private static final int[] GAP_OFFSET_X = new int[98];
    private static final int[] GAP_OFFSET_Y = new int[98];
    private static final int[] GAP_OFFSET_Z = new int[98];
    private static final int[] GAP_OFFSET_TENSOR_INDEX = new int[98];

    static {
        int idx = 0;
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (x == 0 && y == 0 && z == 0) continue;
                    OFFSET_X[idx] = x;
                    OFFSET_Y[idx] = y;
                    OFFSET_Z[idx] = z;
                    OFFSET_TENSOR_INDEX[idx] = x + y * TENSOR_DIM + z * TENSOR_AREA;
                    idx++;
                }
            }
        }
        int gIdx = 0;
        for (int x = -2; x <= 2; x++) {
            for (int y = -2; y <= 2; y++) {
                for (int z = -2; z <= 2; z++) {
                    if (Math.abs(x) <= 1 && Math.abs(y) <= 1 && Math.abs(z) <= 1) continue;
                    GAP_OFFSET_X[gIdx] = x;
                    GAP_OFFSET_Y[gIdx] = y;
                    GAP_OFFSET_Z[gIdx] = z;
                    GAP_OFFSET_TENSOR_INDEX[gIdx] = x + y * TENSOR_DIM + z * TENSOR_AREA;
                    gIdx++;
                }
            }
        }
    }

    private static class UnloadedDropRef {
        final ResourceKey<Level> dimension;
        final ChunkPos chunkPos;
        final UUID entityUuid;
        boolean ticketAdded = false;
        int waitTicks = 0;

        UnloadedDropRef(ResourceKey<Level> dimension, ChunkPos chunkPos, UUID entityUuid) {
            this.dimension = dimension;
            this.chunkPos = chunkPos;
            this.entityUuid = entityUuid;
        }
    }

    private record DeferredRegistration(UUID playerUuid, Entity entity) {}

    private static final Map<UUID, Set<Entity>> magnetDrops = new HashMap<>();
    private static final Map<Entity, UUID> entityToOwner = new IdentityHashMap<>();
    private static final Map<UUID, Map<UUID, UnloadedDropRef>> pendingUnloadedDrops = new HashMap<>();
    private static final List<DeferredRegistration> deferredRegistrations = new ArrayList<>();
    private static boolean isTickingMagnetDrops = false;
    private static final Queue<QueuedMineJob> activeMineJobs = new ArrayDeque<>();
    private static final Queue<BatchedMineJob> activeBatchJobs = new ArrayDeque<>();
    private static boolean initialized = false;

    public static void initialize() {
        if (initialized) return;
        initialized = true;
        // Run before world/entity ticks so items & XP orbs are already inside the player's pickup hitbox during player.tick()
        ServerTickEvents.START_SERVER_TICK.register(server -> tickMagnetDrops(server, true));
        // Run after world/entity ticks to catch teleports/movement & newly spawned drops immediately
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            tickMagnetDrops(server, false);
            tickMineJobs();
            tickBatchJobs();
        });
        // Re-attach tagged VeinMiner drops whenever their chunk loads (e.g. after disconnect/reconnect or world reload)
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (!(entity instanceof ItemEntity) && !(entity instanceof ExperienceOrb)) {
                return;
            }
            UUID owner = getMagnetOwnerFromTags(entity);
            if (owner != null) {
                registerMagnetDropInternal(owner, entity, false);
            }
        });
    }

    public static void resetRuntimeState() {
        activeMineJobs.clear();
        activeBatchJobs.clear();
        magnetDrops.clear();
        entityToOwner.clear();
        pendingUnloadedDrops.clear();
        deferredRegistrations.clear();
        playerShapePrefs.clear();
        playerActivationStates.clear();
        forceBypassPlayers.clear();
        VeinUndoAndTools.resetRuntimeState();
        isTickingMagnetDrops = false;
    }

    public static boolean onBlockBreak(Level world, Player player, BlockPos pos, BlockState state, BlockEntity blockEntity) {
        return handleBlockBreak(world, player, pos, state, blockEntity, false);
    }

    public static boolean forceAutomineBlockBreak(Level world, Player player, BlockPos pos, BlockState state) {
        return handleBlockBreak(world, player, pos, state, null, true);
    }

    private static BlockMiningData getMiningData(Block block) {
        int blockIdInt = BuiltInRegistries.BLOCK.getId(block);
        if (blockIdInt >= FAST_CONFIG_CACHE.length) {
            int newSize = Math.max(BuiltInRegistries.BLOCK.size() + 256, blockIdInt + 256);
            FAST_CONFIG_CACHE = Arrays.copyOf(FAST_CONFIG_CACHE, newSize);
        }

        BlockMiningData data = FAST_CONFIG_CACHE[blockIdInt];
        if (data == null) {
            VeinMinerConfig config = VeinMinerConfig.get();
            String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
            boolean disabled = config.isDisabledBlock(blockId);
            int lim = config.blockLimits.getOrDefault(blockId, -1);
            int effectiveBlockLimit = VeinMinerConfig.clamp(
                    lim != -1 ? lim : config.maxVeinSize,
                    VeinMinerConfig.MIN_VEIN_LIMIT,
                    VeinMinerConfig.MAX_VEIN_LIMIT
            );
            int autoCap = config.getEffectiveAutoMineCap(blockId);
            int effectiveAutoLimit = autoCap > 0 ? autoCap : effectiveBlockLimit;
            BlockState defState = block.defaultBlockState();
            boolean taggedOre = defState.is(C_ORES) || defState.is(FORGE_ORES);
            boolean ore = (lim != -1) || taggedOre || VeinMinerConfig.isOreName(BuiltInRegistries.BLOCK.getKey(block).getPath());
            boolean dmgPerBlock = config.isDamagePerBlockFor(blockId);
            boolean mayBePoi = false;
            List<BlockState> states = block.getStateDefinition().getPossibleStates();
            for (int s = 0; s < states.size(); s++) {
                if (PoiTypes.forState(states.get(s)).isPresent()) {
                    mayBePoi = true;
                    break;
                }
            }
            data = new BlockMiningData(disabled, lim, effectiveAutoLimit, ore, dmgPerBlock, mayBePoi);
            FAST_CONFIG_CACHE[blockIdInt] = data;
        }
        return data;
    }

    /** O(1) cached check for whether {@code block} is a default ore or explicitly configured in {@code blockLimits}. */
    public static boolean isProtectedOreOrConfigured(Block block) {
        BlockMiningData data = getMiningData(block);
        return data.isOre || data.limit != -1;
    }

    public static int getEffectiveBlockLimit(Block block) {
        BlockMiningData data = getMiningData(block);
        int raw = data.limit != -1 ? data.limit : VeinMinerConfig.get().maxVeinSize;
        return VeinMinerConfig.clamp(raw, VeinMinerConfig.MIN_VEIN_LIMIT, VeinMinerConfig.MAX_VEIN_LIMIT);
    }

    /** Effective max blocks Automine will break for {@code block} (per-target cap &gt; global cap &gt; normal vein limit). */
    public static int getEffectiveAutoMineLimit(Block block) {
        return getMiningData(block).autoMineLimit;
    }

    /** Vein mining accepts vanilla pickaxes plus modded pickaxes/hammers/paxels/multitools; Creative exempts tier checks. */
    private static boolean hasVeinTool(Player player, BlockState state) {
        if (!isValidPickaxe(player.getMainHandItem())) {
            return false;
        }
        return player.isCreative() || player.hasCorrectToolForDrops(state);
    }

    /**
     * Tool check for Automine: creative mode is always allowed; blocks requiring a specific tool
     * (ores, obsidian, stone, etc.) require a harvest-capable tool; custom non-tool-gated blocks
     * (e.g. glowstone, wood, clay) can be automined with any held item.
     */
    public static boolean hasAutomineTool(Player player, BlockState state) {
        if (player.isCreative()) return true;
        if (state.requiresCorrectToolForDrops()) {
            return player.hasCorrectToolForDrops(state);
        }
        return true;
    }

    public static boolean isToolBlockedBySafetyNet(Player player) {
        if (player.isCreative()) return false;
        ItemStack mainHand = player.getMainHandItem();
        if (!mainHand.isDamageableItem() || !VeinMinerConfig.get().preventToolBreak) return false;
        int reserve = VeinMinerConfig.get().effectiveDurabilityReserve(mainHand.getMaxDamage());
        return mainHand.getDamageValue() >= mainHand.getMaxDamage() - reserve;
    }

    public static boolean canAutomine(Player player, BlockState state) {
        return hasAutomineTool(player, state) && !isToolBlockedBySafetyNet(player);
    }

    /**
     * When Safety Net + damagePerBlock are active on an unenchanted (or non-Unbreaking) tool without
     * positive Luck, caps the BFS/shape block limit to exact remaining safe durability upfront.
     */
    private static int capLimitBySafeDurability(ServerLevel world, ServerPlayer player, Block block, int limit) {
        if (player.isCreative() || limit <= 1 || player.getLuck() > 0.0F) {
            return limit;
        }
        if (!VeinMinerConfig.get().preventToolBreak || !getMiningData(block).damagePerBlock) {
            return limit;
        }
        ItemStack tool = player.getMainHandItem();
        if (!tool.isDamageableItem()) {
            return limit;
        }
        int reserve = VeinMinerConfig.get().effectiveDurabilityReserve(tool.getMaxDamage());
        int remaining = tool.getMaxDamage() - tool.getDamageValue() - reserve;
        if (remaining >= limit) {
            return limit;
        }
        if (tool.isEnchanted()) {
            Holder<Enchantment> unbreaking = world.registryAccess()
                    .lookup(Registries.ENCHANTMENT)
                    .flatMap(reg -> reg.get(Enchantments.UNBREAKING))
                    .orElse(null);
            if (unbreaking != null && EnchantmentHelper.getItemEnchantmentLevel(unbreaking, tool) > 0) {
                return limit;
            }
        }
        return Math.max(1, remaining);
    }

    private static boolean handleBlockBreak(Level world, Player player, BlockPos pos, BlockState state, BlockEntity blockEntity, boolean isAutominer) {
        if (IS_MINING.get()) return true;

        if (!world.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            ServerLevel serverLevel = (ServerLevel) world;
            Block block = state.getBlock();
            BlockMiningData data = getMiningData(block);

            // One-shot /veinminer force bypass arms the very next block break regardless of activation or whitelist
            boolean forceNext = !isAutominer && consumeForceNextBreak(serverPlayer);

            // Wrong-tool ore protection always runs regardless of active mining shape (Creative is exempt)
            if ((isAutominer || (!data.disabled && data.isOre))
                    && !player.isCreative()
                    && state.requiresCorrectToolForDrops()
                    && !player.hasCorrectToolForDrops(state)) {
                serverPlayer.sendOverlayMessage(Component.literal("§cYou need a better pickaxe to mine this."));
                return false;
            }

            // Automine always harvests connected ore veins (shapeless)
            String activeShape = isAutominer ? MiningShape.SHAPELESS : getPlayerShapeId(serverPlayer);
            if (!MiningShape.isShapeless(activeShape)) {
                if (!forceNext && !isActivationActive(serverPlayer)) {
                    return true;
                }
                if (forceNext || MiningShape.hasShapedTool(player, state)) {
                    if (isToolBlockedBySafetyNet(player)) {
                        int reserve = VeinMinerConfig.get().effectiveDurabilityReserve(player.getMainHandItem().getMaxDamage());
                        serverPlayer.sendOverlayMessage(Component.literal("§cVeinMiner Safety Net: tool durability reserve (" + reserve + ") reached!"));
                        return false;
                    }
                    Direction hitFace = MiningShape.resolveHitFace(player, pos);
                    int maxBlocks = VeinMinerConfig.clamp(
                            VeinMinerConfig.get().maxVeinSize,
                            VeinMinerConfig.MIN_VEIN_LIMIT,
                            VeinMinerConfig.MAX_VEIN_LIMIT
                    );
                    maxBlocks = capLimitBySafeDurability(serverLevel, serverPlayer, block, maxBlocks);
                    int tunnelDepth = getPlayerTunnelDepth(serverPlayer);
                    mineShaped(serverLevel, serverPlayer, pos, state, hitFace, activeShape, tunnelDepth, maxBlocks);
                    return false;
                }
                return true;
            }

            if (!isAutominer && !forceNext && (data.disabled || !data.isOre)) {
                return true;
            }

            if (!isAutominer && !forceNext && !isActivationActive(serverPlayer)) {
                return true;
            }

            boolean toolOk = isAutominer
                    ? hasAutomineTool(player, state)
                    : (forceNext ? (player.isCreative() || !state.requiresCorrectToolForDrops() || player.hasCorrectToolForDrops(state)) : hasVeinTool(player, state));
            if (toolOk) {
                if (isToolBlockedBySafetyNet(player)) {
                    int reserve = VeinMinerConfig.get().effectiveDurabilityReserve(player.getMainHandItem().getMaxDamage());
                    serverPlayer.sendOverlayMessage(Component.literal("§cVeinMiner Safety Net: tool durability reserve (" + reserve + ") reached!"));
                    return false;
                }

                int limit = isAutominer ? getEffectiveAutoMineLimit(block) : getEffectiveBlockLimit(block);
                limit = capLimitBySafeDurability(serverLevel, serverPlayer, block, limit);
                mineVein(serverLevel, serverPlayer, pos, state, block, limit);
                return false;
            }
        }
        return true;
    }

    /**
     * Collects up to {@code maxBlocks} connected blocks of {@code targetBlock} into {@link #BLOCKS_TO_BREAK_BUFFER}.
     * Shared with {@link AutoMinerLogic} so both subsystems reuse a single L1-resident bit-tensor and section cache.
     */
    static int collectVeinBlocks(ServerLevel world, int startX, int startY, int startZ, Block targetBlock, int maxBlocks) {
        return collectVeinBlocks(world, startX, startY, startZ, targetBlock, maxBlocks, null);
    }

    /**
     * Collects up to {@code maxBlocks} connected blocks of {@code targetBlock} into {@link #BLOCKS_TO_BREAK_BUFFER}.
     * Supports zero-BFS-cost linked block groups, O(1) crop-maturity awareness, optional 1-block gap bridging,
     * and optional compact-cube frontier trimming on cap.
     */
    static int collectVeinBlocks(ServerLevel world, int startX, int startY, int startZ, Block targetBlock, int maxBlocks, BlockState originState) {
        VeinMinerConfig cfg = VeinMinerConfig.get();
        int clampedMax = Math.max(1, maxBlocks);
        boolean cubeTrim = cfg.cubeFallbackOnCap && clampedMax > 1;
        int searchLimit = cubeTrim ? Math.min(clampedMax + 64, VeinMinerConfig.MAX_VEIN_LIMIT) : clampedMax;
        long[] blocksToBreak = BLOCKS_TO_BREAK_BUFFER.get();
        if (blocksToBreak.length < searchLimit) {
            blocksToBreak = new long[searchLimit];
            BLOCKS_TO_BREAK_BUFFER.set(blocksToBreak);
        }

        boolean bridgeGap = cfg.bridgeOneBlockGap;
        int cropFilter = (cfg.distinguishGrownCrops && originState != null) ? getCropMaturityFilter(originState) : 0;

        int dirtyCount = 0;
        boolean useTensor = true;
        long[] tensor = VISITED_TENSOR.get();
        int[] dirtyWords = TENSOR_DIRTY_WORDS.get();
        LongOpenHashSet visitedSet = null;
        FastSectionScanner.SectionTargetLookup sectionLookup = BFS_SECTION_LOOKUP.get();
        sectionLookup.begin(world, targetBlock, getBlockGroupId(targetBlock), cropFilter);

        try {
            int head = 0;
            int tail = 0;

            blocksToBreak[tail++] = BlockPos.asLong(startX, startY, startZ);

            int centerWord = TENSOR_CENTER_INDEX >> 6;
            tensor[centerWord] = 1L << TENSOR_CENTER_INDEX;
            dirtyWords[dirtyCount++] = centerWord;

            while (head < tail && tail < searchLimit) {
                long current = blocksToBreak[head++];

                int cx = BlockPos.getX(current);
                int cy = BlockPos.getY(current);
                int cz = BlockPos.getZ(current);

                int baseDx = cx - startX + MAX_TENSOR_RADIUS;
                int baseDy = cy - startY + MAX_TENSOR_RADIUS;
                int baseDz = cz - startZ + MAX_TENSOR_RADIUS;

                if (useTensor && !bridgeGap
                        && baseDx > 0 && baseDx < TENSOR_DIM - 1
                        && baseDy > 0 && baseDy < TENSOR_DIM - 1
                        && baseDz > 0 && baseDz < TENSOR_DIM - 1) {
                    int baseIndex = baseDx + baseDy * TENSOR_DIM + baseDz * TENSOR_AREA;
                    int lx = cx & 15;
                    int ly = cy & 15;
                    int lz = cz & 15;

                    // Ultra-fast same-section interior path (~70% of blocks): resolve CachedSection ONCE
                    if (lx >= 1 && lx <= 14 && ly >= 1 && ly <= 14 && lz >= 1 && lz <= 14) {
                        FastSectionScanner.SectionTargetLookup.CachedSection slot = sectionLookup.resolveSlot(cx, cy, cz);
                        if (slot == null || !slot.hasTarget()) {
                            continue;
                        }
                        for (int i = 0; i < 26; i++) {
                            int tensorIndex = baseIndex + OFFSET_TENSOR_INDEX[i];
                            int longIdx = tensorIndex >> 6;
                            long bitMask = 1L << tensorIndex;
                            long prevWord = tensor[longIdx];
                            if ((prevWord & bitMask) == 0L) {
                                if (prevWord == 0L) {
                                    dirtyWords[dirtyCount++] = longIdx;
                                }
                                tensor[longIdx] = prevWord | bitMask;
                                int ox = OFFSET_X[i];
                                int oy = OFFSET_Y[i];
                                int oz = OFFSET_Z[i];
                                if (slot.isLocalTarget(sectionLookup, lx + ox, ly + oy, lz + oz)) {
                                    blocksToBreak[tail++] = BlockPos.asLong(cx + ox, cy + oy, cz + oz);
                                    if (tail >= searchLimit) break;
                                }
                            }
                        }
                        continue;
                    }

                    // Hoisted tensor-interior path for section-boundary blocks
                    for (int i = 0; i < 26; i++) {
                        int tensorIndex = baseIndex + OFFSET_TENSOR_INDEX[i];
                        int longIdx = tensorIndex >> 6;
                        long bitMask = 1L << tensorIndex;
                        long prevWord = tensor[longIdx];
                        if ((prevWord & bitMask) == 0L) {
                            if (prevWord == 0L) {
                                dirtyWords[dirtyCount++] = longIdx;
                            }
                            tensor[longIdx] = prevWord | bitMask;
                            int nx = cx + OFFSET_X[i];
                            int ny = cy + OFFSET_Y[i];
                            int nz = cz + OFFSET_Z[i];
                            if (sectionLookup.isTarget(nx, ny, nz)) {
                                blocksToBreak[tail++] = BlockPos.asLong(nx, ny, nz);
                                if (tail >= searchLimit) break;
                            }
                        }
                    }
                    continue;
                }

                int baseIndex = baseDx + baseDy * TENSOR_DIM + baseDz * TENSOR_AREA;
                int passCount = bridgeGap ? 2 : 1;
                for (int pass = 0; pass < passCount && tail < searchLimit; pass++) {
                    int[] oxArr = pass == 0 ? OFFSET_X : GAP_OFFSET_X;
                    int[] oyArr = pass == 0 ? OFFSET_Y : GAP_OFFSET_Y;
                    int[] ozArr = pass == 0 ? OFFSET_Z : GAP_OFFSET_Z;
                    int[] otArr = pass == 0 ? OFFSET_TENSOR_INDEX : GAP_OFFSET_TENSOR_INDEX;
                    int len = oxArr.length;
                    for (int i = 0; i < len; i++) {
                        int nx = cx + oxArr[i];
                        int ny = cy + oyArr[i];
                        int nz = cz + ozArr[i];

                        if (useTensor) {
                            int ndx = baseDx + oxArr[i];
                            int ndy = baseDy + oyArr[i];
                            int ndz = baseDz + ozArr[i];
                            if (ndx < 0 || ndx >= TENSOR_DIM || ndy < 0 || ndy >= TENSOR_DIM || ndz < 0 || ndz >= TENSOR_DIM) {
                                visitedSet = new LongOpenHashSet(Math.max(dirtyCount * 16, 256));
                                for (int d = 0; d < dirtyCount; d++) {
                                    int w = dirtyWords[d];
                                    long bits = tensor[w];
                                    tensor[w] = 0L;
                                    int baseBit = w << 6;
                                    while (bits != 0L) {
                                        int idx = baseBit | Long.numberOfTrailingZeros(bits);
                                        bits &= (bits - 1L);
                                        int rz = idx / TENSOR_AREA;
                                        int rem = idx - rz * TENSOR_AREA;
                                        int ry = rem / TENSOR_DIM;
                                        int rx = rem - ry * TENSOR_DIM;
                                        visitedSet.add(BlockPos.asLong(
                                                startX + rx - MAX_TENSOR_RADIUS,
                                                startY + ry - MAX_TENSOR_RADIUS,
                                                startZ + rz - MAX_TENSOR_RADIUS
                                        ));
                                    }
                                }
                                dirtyCount = 0;
                                useTensor = false;
                            }
                        }

                        boolean isUnvisited;
                        if (useTensor) {
                            int tensorIndex = baseIndex + otArr[i];
                            int longIdx = tensorIndex >> 6;
                            long bitMask = 1L << tensorIndex;
                            long prevWord = tensor[longIdx];
                            isUnvisited = (prevWord & bitMask) == 0L;
                            if (isUnvisited) {
                                if (prevWord == 0L) {
                                    dirtyWords[dirtyCount++] = longIdx;
                                }
                                tensor[longIdx] = prevWord | bitMask;
                            }
                        } else {
                            isUnvisited = visitedSet.add(BlockPos.asLong(nx, ny, nz));
                        }

                        if (isUnvisited && sectionLookup.isTarget(nx, ny, nz)) {
                            blocksToBreak[tail++] = BlockPos.asLong(nx, ny, nz);
                            if (tail >= searchLimit) break;
                        }
                    }
                }
            }

            // Optional compact-cube cap trim: sort beyond origin by squared Euclidean distance and keep tightest clampedMax
            if (cubeTrim && tail > clampedMax) {
                sortPackedByDistance(blocksToBreak, 1, tail, startX, startY, startZ);
                tail = clampedMax;
            }
            return Math.min(tail, clampedMax);
        } finally {
            sectionLookup.end();
            for (int i = 0; i < dirtyCount; i++) {
                tensor[dirtyWords[i]] = 0L;
            }
        }
    }

    /** Insertion/shell sort by squared Euclidean distance from origin (0 heap allocations, ~1 us for <= 1024 blocks). */
    private static void sortPackedByDistance(long[] arr, int from, int to, int ox, int oy, int oz) {
        int n = to - from;
        if (n <= 1) return;
        for (int gap = n >>> 1; gap > 0; gap >>>= 1) {
            for (int i = from + gap; i < to; i++) {
                long v = arr[i];
                int ddx = BlockPos.getX(v) - ox;
                int ddy = BlockPos.getY(v) - oy;
                int ddz = BlockPos.getZ(v) - oz;
                int dv = ddx * ddx + ddy * ddy + ddz * ddz;
                int j = i;
                while (j >= from + gap) {
                    long u = arr[j - gap];
                    int ux = BlockPos.getX(u) - ox;
                    int uy = BlockPos.getY(u) - oy;
                    int uz = BlockPos.getZ(u) - oz;
                    if (ux * ux + uy * uy + uz * uz <= dv) break;
                    arr[j] = u;
                    j -= gap;
                }
                arr[j] = v;
            }
        }
    }

    /** Returns the thread-local packed-position buffer populated by the immediately preceding {@link #collectVeinBlocks} call. */
    static long[] getLastBfsBuffer() {
        return BLOCKS_TO_BREAK_BUFFER.get();
    }

    private static void accumulateDrop(List<ItemStack> pending, ItemStack incoming) {
        if (incoming.isEmpty()) return;
        int maxStack = incoming.getMaxStackSize();
        if (maxStack > 1) {
            // Reverse scan hits the trailing partial stack in O(1) instead of scanning full 64-stacks on mega-veins.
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
        for (int i = 0; i < pending.size(); i++) {
            ItemStack stack = pending.get(i);
            if (stack.isEmpty()) continue;
            if (!player.getInventory().add(stack) && !stack.isEmpty()) {
                ItemEntity dropEntity = player.drop(stack, false, Prediction.SERVER_ONLY);
                if (dropEntity != null) {
                    prepareMagnetItem(player, dropEntity);
                }
            }
        }
    }

    private static final Direction[] CARDINAL_DIRS = Direction.values();

    private static final class BatchedMineJob {
        final ServerLevel level;
        final ServerPlayer player;
        final Block primaryBlock;
        final int targetGroupId;
        final boolean isShaped;
        final long[] blocks;
        final int length;
        final VeinUndoAndTools.UndoRecord undoRecord;
        int cursor = 0;

        BatchedMineJob(ServerLevel level, ServerPlayer player, Block primaryBlock, int targetGroupId, boolean isShaped, long[] blocks, int length, VeinUndoAndTools.UndoRecord undoRecord) {
            this.level = level;
            this.player = player;
            this.primaryBlock = primaryBlock;
            this.targetGroupId = targetGroupId;
            this.isShaped = isShaped;
            this.blocks = blocks;
            this.length = length;
            this.undoRecord = undoRecord;
        }
    }

    private static void tickBatchJobs() {
        if (activeBatchJobs.isEmpty()) return;
        long deadlineNs = System.nanoTime() + (long) VeinMinerConfig.get().maxTickMillis * 1_000_000L;
        int count = activeBatchJobs.size();
        for (int i = 0; i < count; i++) {
            if (i > 0 && System.nanoTime() >= deadlineNs) {
                break;
            }
            BatchedMineJob job = activeBatchJobs.poll();
            if (job == null) continue;
            if (job.player.hasDisconnected() || !job.player.isAlive() || job.player.level() != job.level) {
                continue;
            }
            int end = Math.min(job.length, job.cursor + MAX_INSTANT_BATCH_BLOCKS);
            int nextCursor;
            IS_MINING.set(true);
            try {
                BlockPos sliceStart = BlockPos.of(job.blocks[job.cursor]);
                nextCursor = executeMinedBatch(
                        job.level, job.player, sliceStart,
                        job.primaryBlock, job.targetGroupId, job.isShaped,
                        job.blocks, job.cursor, end,
                        false, false, job.undoRecord, deadlineNs
                );
            } finally {
                IS_MINING.set(false);
            }
            if (nextCursor > job.cursor) {
                job.cursor = nextCursor;
                if (job.cursor < job.length) {
                    activeBatchJobs.offer(job);
                }
            }
        }
    }

    private static void mineVein(ServerLevel world, ServerPlayer player, BlockPos startPos, BlockState originState, Block targetBlock, int maxBlocks) {
        IS_MINING.set(true);
        try {
            int tail = collectVeinBlocks(world, startPos.getX(), startPos.getY(), startPos.getZ(), targetBlock, maxBlocks, originState);
            if (tail == 0) return;
            long[] buf = BLOCKS_TO_BREAK_BUFFER.get();
            int groupId = getBlockGroupId(targetBlock);
            dispatchMinedBatch(world, player, startPos, targetBlock, groupId, false, buf, tail);
        } finally {
            IS_MINING.set(false);
        }
    }

    private static void mineShaped(
            ServerLevel world,
            ServerPlayer player,
            BlockPos startPos,
            BlockState startState,
            Direction hitFace,
            String shapeId,
            int tunnelDepth,
            int maxBlocks
    ) {
        IS_MINING.set(true);
        try {
            int clampedMax = Math.max(1, maxBlocks);
            long[] blocksToBreak = BLOCKS_TO_BREAK_BUFFER.get();
            if (blocksToBreak.length < clampedMax) {
                blocksToBreak = new long[clampedMax];
                BLOCKS_TO_BREAK_BUFFER.set(blocksToBreak);
            }
            int tail = MiningShape.collectShapedBlocks(
                    world, player, startPos, startState, hitFace,
                    VeinMinerConfig.get(), shapeId, tunnelDepth, clampedMax, blocksToBreak
            );
            if (tail == 0) return;
            dispatchMinedBatch(world, player, startPos, startState.getBlock(), 0, true, blocksToBreak, tail);
        } finally {
            IS_MINING.set(false);
        }
    }

    private static void dispatchMinedBatch(
            ServerLevel world,
            ServerPlayer player,
            BlockPos startPos,
            Block primaryBlock,
            int targetGroupId,
            boolean isShaped,
            long[] blocks,
            int tail
    ) {
        VeinUndoAndTools.UndoRecord undoRecord = VeinUndoAndTools.beginUndoRecord(player, world);
        if (tail <= MAX_INSTANT_BATCH_BLOCKS) {
            executeMinedBatch(world, player, startPos, primaryBlock, targetGroupId, isShaped, blocks, 0, tail, true, true, undoRecord, 0L);
            VeinUndoAndTools.discardEmptyRecord(player, undoRecord);
            return;
        }
        // Tick-budgeted mega-batch safety: break the first 192 blocks immediately, stream remainder at 192/tick with nanosecond TPS guard.
        int nextCursor = executeMinedBatch(
                world, player, startPos, primaryBlock, targetGroupId, isShaped,
                blocks, 0, MAX_INSTANT_BATCH_BLOCKS,
                true, true, undoRecord, 0L
        );
        if (nextCursor > 0 && nextCursor < tail) {
            int rem = tail - nextCursor;
            long[] tailCopy = Arrays.copyOfRange(blocks, nextCursor, tail);
            activeBatchJobs.offer(new BatchedMineJob(world, player, primaryBlock, targetGroupId, isShaped, tailCopy, rem, undoRecord));
        } else if (nextCursor <= 0) {
            VeinUndoAndTools.discardEmptyRecord(player, undoRecord);
        }
    }

    /**
     * Executes breaking {@code blocks[fromIdx..toIdx)}. Returns the next cursor index to resume from
     * (either {@code toIdx} or earlier if the nanosecond TPS guard triggered), or {@code -1} if stopped
     * early by tool safety net or swapped tool.
     */
    private static int executeMinedBatch(
            ServerLevel world,
            ServerPlayer player,
            BlockPos startPos,
            Block primaryBlock,
            int targetGroupId,
            boolean isShaped,
            long[] blocksToBreak,
            int fromIdx,
            int toIdx,
            boolean chargeSingleDurability,
            boolean playBreakEffect,
            VeinUndoAndTools.UndoRecord undoRecord,
            long deadlineNs
    ) {
        int sliceLen = toIdx - fromIdx;
        if (sliceLen <= 0) return -1;

        LongOpenHashSet minedSet = null;
        LongOpenHashSet exteriorNotified = null;
        ArrayList<ItemStack> pendingDrops = null;
        Reference2IntOpenHashMap<Block> extraStats = null;
        VeinBatchState batch = BATCH_STATE.get();
        boolean capturingXp = false;
        boolean suppressingNav = false;
        boolean stoppedEarly = false;
        try {
            VeinMinerConfig cfg = VeinMinerConfig.get();
            ItemStack mainHand = player.getMainHandItem();
            boolean isDamageable = mainHand.isDamageableItem();
            boolean preventToolBreak = cfg.preventToolBreak;
            int safetyReserve = isDamageable ? cfg.effectiveDurabilityReserve(mainHand.getMaxDamage()) : 1;
            boolean damagePerBlock = getMiningData(primaryBlock).damagePerBlock;
            boolean isCreative = player.isCreative();
            boolean fireBreakEvents = cfg.fireBreakEventsPerBlock;
            boolean allowIceMelt = cfg.enableIceMelting
                    && !EnchantmentHelper.hasTag(mainHand, EnchantmentTags.PREVENTS_ICE_MELTING);
            boolean dimWaterEvaporates = allowIceMelt
                    && Boolean.TRUE.equals(world.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, startPos));

            if (!isCreative && isDamageable && preventToolBreak && mainHand.getDamageValue() >= mainHand.getMaxDamage() - safetyReserve) {
                return -1;
            }

            boolean useTwoPhase = sliceLen >= TWO_PHASE_BREAK_THRESHOLD;
            if (useTwoPhase) {
                minedSet = MINED_SET_BUFFER.get();
                minedSet.clear();
            }
            if (!isCreative) {
                pendingDrops = PENDING_DROPS_BUFFER.get();
                pendingDrops.clear();
                batch.xpCaptureLevel = world;
                batch.capturedXp = 0L;
                activeXpCaptureLevel = world;
                capturingXp = true;
            }
            if (sliceLen >= NAV_BATCH_THRESHOLD) {
                batch.navSuppressLevel = world;
                activeNavSuppressLevel = world;
                suppressingNav = true;
            }

            // Batch durability into 1 hurtAndBreak(minedCount) call when safe & no active True Luck
            int safeBudget = isDamageable ? (mainHand.getMaxDamage() - mainHand.getDamageValue() - (preventToolBreak ? safetyReserve : 0)) : 0;
            boolean batchDurability = !isCreative && isDamageable && damagePerBlock
                    && safeBudget >= sliceLen && player.getLuck() <= 0.0F;
            boolean useDirectChunkWrite = useTwoPhase && suppressingNav;
            ServerLevelAccess fastLevel = (ServerLevelAccess) world;
            BlockPos.MutableBlockPos breakMut = PHASE1_MUTABLE.get();

            LevelChunk dropChunk = null;
            boolean dropChunkTicking = false;
            long dropChunkPos = Long.MIN_VALUE;
            int minedCount = 0;
            int primaryMinedCount = 0;
            BlockState airState = Blocks.AIR.defaultBlockState();
            int setFlags = useTwoPhase ? (2 | 16) : 3;

            int startX = startPos.getX();
            int startY = startPos.getY();
            int startZ = startPos.getZ();
            long startLong = startPos.asLong();
            int farX = startX, farY = startY, farZ = startZ;
            int farDistSqr = 0;
            int reachedIdx = toIdx;

            for (int i = fromIdx; i < toIdx; i++) {
                if (deadlineNs != 0L && (i & 15) == 0 && i > fromIdx && System.nanoTime() >= deadlineNs) {
                    reachedIdx = i;
                    break;
                }
                if (!isCreative && isDamageable && damagePerBlock && !batchDurability) {
                    if (mainHand.isEmpty() || player.getMainHandItem() != mainHand) {
                        stoppedEarly = true;
                        break;
                    }
                    if (preventToolBreak && mainHand.getDamageValue() >= mainHand.getMaxDamage() - safetyReserve) {
                        stoppedEarly = true;
                        break;
                    }
                }

                long posLong = blocksToBreak[i];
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
                Block actualBlock = state.getBlock();
                if (isShaped) {
                    if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) {
                        continue;
                    }
                } else {
                    if (actualBlock != primaryBlock && (targetGroupId == 0 || getBlockGroupId(actualBlock) != targetGroupId)) {
                        continue;
                    }
                }

                if (FarmGuard.isFarmBlock(world, breakMut)) {
                    continue;
                }
                BlockEntity be = state.hasBlockEntity()
                        ? (dropChunk != null ? dropChunk.getBlockEntity(breakMut) : world.getBlockEntity(breakMut))
                        : null;

                // Optional per-block Fabric break event for land-claim / protection mod compatibility
                if (fireBreakEvents && posLong != startLong) {
                    if (!PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world, player, breakMut.immutable(), state, be)) {
                        continue;
                    }
                }

                // Vanilla-faithful Ice melting when broken without Silk Touch (matches MC 26.4 IceBlock.playerDestroy)
                BlockState replacementState = airState;
                if (!isCreative && allowIceMelt && !dimWaterEvaporates && actualBlock instanceof IceBlock iceBlock) {
                    BlockPos belowPos = breakMut.below();
                    BlockState belowState = world.getBlockState(belowPos);
                    if (belowState.is(BlockTags.ICE_MELTS_WHEN_DESTROYED_ABOVE) || belowState.liquid()) {
                        replacementState = iceBlock.meltsInto();
                    }
                }

                if (!isCreative) {
                    // Standard Block.getDrops ensures True Luck's BlockDropsLuckMixin & all other Fabric mods apply cleanly
                    List<ItemStack> drops = Block.getDrops(state, world, breakMut, be, player, mainHand);
                    for (int d = 0; d < drops.size(); d++) {
                        accumulateDrop(pendingDrops, drops.get(d));
                    }
                    state.spawnAfterBreak(world, breakMut, mainHand, true, player);

                    if (isDamageable && damagePerBlock && !batchDurability) {
                        mainHand.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                    }
                }

                if (undoRecord != null) {
                    undoRecord.recordBlock(posLong, state);
                }

                if (useDirectChunkWrite && dropChunk != null && replacementState == airState) {
                    BlockState prev = dropChunk.setBlockState(breakMut, airState, setFlags);
                    if (prev != null) {
                        fastLevel.veinminer$fastNotifyBlockCleared(
                                breakMut, prev, airState, dropChunkTicking, getMiningData(actualBlock).mayBePoi
                        );
                    }
                } else {
                    BlockPos imm = breakMut.immutable();
                    world.setBlock(imm, replacementState, replacementState == airState ? setFlags : 3);
                    if (replacementState != airState && replacementState.is(Blocks.WATER)) {
                        world.scheduleTick(imm, Fluids.WATER, Fluids.WATER.getTickDelay(world));
                    }
                }
                if (minedSet != null && replacementState == airState) {
                    minedSet.add(posLong);
                }
                if (suppressingNav) {
                    int ddx = x - startX;
                    int ddy = y - startY;
                    int ddz = z - startZ;
                    int d2 = ddx * ddx + ddy * ddy + ddz * ddz;
                    if (d2 > farDistSqr) {
                        farDistSqr = d2;
                        farX = x;
                        farY = y;
                        farZ = z;
                    }
                }
                minedCount++;
                if (actualBlock == primaryBlock) {
                    primaryMinedCount++;
                } else {
                    if (extraStats == null) {
                        extraStats = EXTRA_STATS_BUFFER.get();
                        extraStats.clear();
                    }
                    extraStats.addTo(actualBlock, 1);
                }
            }

            // Restore normal sendBlockUpdated before Phase 2 and notify navigating mobs once (or twice for wide veins/tunnels)
            if (suppressingNav) {
                batch.navSuppressLevel = null;
                activeNavSuppressLevel = null;
                suppressingNav = false;
                if (minedCount > 0) {
                    BlockState oldDefault = primaryBlock.defaultBlockState();
                    world.sendBlockUpdated(startPos, oldDefault, airState, 2);
                    if (farDistSqr > 16) {
                        world.sendBlockUpdated(new BlockPos(farX, farY, farZ), oldDefault, airState, 2);
                    }
                }
            }

            // Phase 2: notify ONLY exterior non-air cardinal neighbors (chunk-cached air check skips ~30-50% of faces
            // in caves/tunnels with zero BlockPos allocations, zero neighborChanged, and zero neighborShapeChanged!).
            if (minedSet != null && !minedSet.isEmpty()) {
                exteriorNotified = EXTERIOR_NOTIFIED_BUFFER.get();
                exteriorNotified.clear();
                BlockPos.MutableBlockPos p2Mut = PHASE2_MUTABLE.get();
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
                    for (int d = 0; d < CARDINAL_DIRS.length; d++) {
                        Direction dir = CARDINAL_DIRS[d];
                        int nx = x + dir.getStepX();
                        int ny = y + dir.getStepY();
                        int nz = z + dir.getStepZ();
                        if (ny < minY || ny >= maxY) continue;
                        long nLong = BlockPos.asLong(nx, ny, nz);
                        if (minedSet.contains(nLong)) {
                            continue;
                        }
                        int ncx = nx >> 4;
                        int ncz = nz >> 4;
                        if (ncx != p2CX || ncz != p2CZ) {
                            p2Chunk = world.getChunkSource().getChunkNow(ncx, ncz);
                            p2CX = ncx;
                            p2CZ = ncz;
                        }
                        if (p2Chunk == null) continue;
                        p2Mut.set(nx, ny, nz);
                        if (p2Chunk.getBlockState(p2Mut).isAir()) {
                            continue;
                        }
                        if (minedPos == null) {
                            minedPos = new BlockPos(x, y, z);
                        }
                        BlockPos neighborPos = new BlockPos(nx, ny, nz);
                        if (exteriorNotified.add(nLong)) {
                            world.neighborChanged(neighborPos, primaryBlock, null);
                        }
                        world.neighborShapeChanged(dir.getOpposite(), neighborPos, minedPos, airState, 2, 511);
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

            if (minedCount > 0) {
                if (!isCreative) {
                    if (undoRecord != null) {
                        undoRecord.recordDrops(pendingDrops);
                        undoRecord.addXp(capturedXp);
                    }
                    flushDropsToPlayer(player, pendingDrops);
                    if (primaryMinedCount > 0) {
                        player.awardStat(Stats.BLOCK_MINED.get(primaryBlock), primaryMinedCount);
                    }
                    if (extraStats != null) {
                        for (Reference2IntMap.Entry<Block> e : extraStats.reference2IntEntrySet()) {
                            player.awardStat(Stats.BLOCK_MINED.get(e.getKey()), e.getIntValue());
                        }
                    }
                    player.causeFoodExhaustion(0.005F * minedCount);
                    if (batchDurability && !mainHand.isEmpty() && player.getMainHandItem() == mainHand) {
                        mainHand.hurtAndBreak(minedCount, player, EquipmentSlot.MAINHAND);
                    } else if (chargeSingleDurability && isDamageable && !damagePerBlock && !mainHand.isEmpty() && player.getMainHandItem() == mainHand) {
                        mainHand.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                    }
                }

                // Play a single block break sound and particle effect for the entire batch
                if (playBreakEffect) {
                    world.levelEvent(2001, startPos, Block.getId(primaryBlock.defaultBlockState()));
                }

                // Spawn all captured vein XP as a single orb at the player (0 intermediate entities, 0 AABB scans)
                if (!isCreative && capturedXp > 0L) {
                    spawnCapturedVeinXp(world, player, capturedXp);
                }
            }
            return stoppedEarly ? -1 : reachedIdx;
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
                boolean wasLarge = minedSet.size() > 256;
                minedSet.clear();
                if (wasLarge) {
                    minedSet.trim(128);
                }
            }
            if (exteriorNotified != null) {
                boolean wasLarge = exteriorNotified.size() > 256;
                exteriorNotified.clear();
                if (wasLarge) {
                    exteriorNotified.trim(128);
                }
            }
            if (pendingDrops != null) {
                pendingDrops.clear();
            }
            if (extraStats != null) {
                extraStats.clear();
            }
        }
    }

    private static void spawnCapturedVeinXp(ServerLevel world, ServerPlayer player, long totalXp) {
        Vec3 playerPos = player.position();
        long remaining = totalXp;
        while (remaining > 0L) {
            int chunk = (int) Math.min(Short.MAX_VALUE, remaining);
            remaining -= chunk;
            ExperienceOrb orb = new ExperienceOrb(world, playerPos, Vec3.ZERO, chunk);
            if (world.addFreshEntity(orb)) {
                registerMagnetDrop(player, orb);
            }
        }
    }

    private static void prepareMagnetItem(ServerPlayer player, ItemEntity dropEntity) {
        dropEntity.setNoPickUpDelay();
        dropEntity.setTarget(player.getUUID());
        snapMagnetEntityToPlayer(dropEntity, player);
        registerMagnetDrop(player, dropEntity);
    }

    private static void snapMagnetEntityToPlayer(Entity e, ServerPlayer player) {
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        double distSqr = e.distanceToSqr(px, py, pz);
        if (distSqr > 1.0E-4) {
            if (distSqr > 64.0) {
                e.snapTo(px, py, pz);
            } else {
                e.setPos(px, py, pz);
            }
            e.setDeltaMovement(0, 0, 0);
            e.needsSync = true;
            e.syncPosition = true;
        } else {
            e.setDeltaMovement(0, 0, 0);
        }
    }

    private static boolean isChunkUnloadRemoval(Entity.RemovalReason reason) {
        return reason == Entity.RemovalReason.UNLOADED_TO_CHUNK || reason == Entity.RemovalReason.UNLOADED_WITH_PLAYER;
    }

    private static void trackUnloadedDrop(UUID playerUuid, Entity e) {
        ResourceKey<Level> dim = e.level().dimension();
        ChunkPos chunkPos = e.chunkPosition();
        pendingUnloadedDrops
                .computeIfAbsent(playerUuid, k -> new HashMap<>())
                .put(e.getUUID(), new UnloadedDropRef(dim, chunkPos, e.getUUID()));
    }

    private static void tickPendingUnloadedDrops(MinecraftServer server) {
        if (pendingUnloadedDrops.isEmpty()) return;
        Iterator<Map.Entry<UUID, Map<UUID, UnloadedDropRef>>> outerIt = pendingUnloadedDrops.entrySet().iterator();
        while (outerIt.hasNext()) {
            Map.Entry<UUID, Map<UUID, UnloadedDropRef>> outerEntry = outerIt.next();
            UUID playerUuid = outerEntry.getKey();
            ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
            if (player == null || !player.isAlive() || player.hasDisconnected()) {
                // Keep pending drops until the player respawns or reconnects
                continue;
            }

            Map<UUID, UnloadedDropRef> refs = outerEntry.getValue();
            Iterator<UnloadedDropRef> refIt = refs.values().iterator();
            while (refIt.hasNext()) {
                UnloadedDropRef ref = refIt.next();
                ServerLevel targetLevel = server.getLevel(ref.dimension);
                if (targetLevel == null) {
                    refIt.remove();
                    continue;
                }

                Entity loaded = targetLevel.getEntity(ref.entityUuid);
                if (loaded != null && !loaded.isRemoved()) {
                    refIt.remove();
                    registerMagnetDropInternal(playerUuid, loaded, false);
                    continue;
                }

                if (!ref.ticketAdded) {
                    targetLevel.getChunkSource().addTicketWithRadius(TicketType.ENDER_PEARL, ref.chunkPos, 1);
                    ref.ticketAdded = true;
                }
                if (++ref.waitTicks > PENDING_RELOAD_MAX_TICKS) {
                    refIt.remove();
                }
            }

            if (refs.isEmpty()) {
                outerIt.remove();
            }
        }
    }

    private static void tickMagnetDrops(MinecraftServer server, boolean checkPendingUnloaded) {
        if (isTickingMagnetDrops) return;
        isTickingMagnetDrops = true;
        try {
            if (checkPendingUnloaded) {
                tickPendingUnloadedDrops(server);
            }

            if (!magnetDrops.isEmpty()) {
                Iterator<Map.Entry<UUID, Set<Entity>>> mapIt = magnetDrops.entrySet().iterator();
                while (mapIt.hasNext()) {
                    Map.Entry<UUID, Set<Entity>> entry = mapIt.next();
                    UUID playerUuid = entry.getKey();
                    ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
                    boolean playerReady = player != null && player.isAlive() && !player.hasDisconnected();

                    Set<Entity> entities = entry.getValue();
                    Iterator<Entity> it = entities.iterator();
                    while (it.hasNext()) {
                        Entity e = it.next();
                        if (e.isRemoved()) {
                            Entity.RemovalReason reason = e.getRemovalReason();
                            if (isChunkUnloadRemoval(reason)) {
                                trackUnloadedDrop(playerUuid, e);
                            }
                            it.remove();
                            entityToOwner.remove(e);
                            continue;
                        }

                        if (!playerReady) {
                            // Player is dead or disconnected: keep tracking so drops teleport once they respawn or reconnect
                            continue;
                        }

                        if (e.level() != player.level()) {
                            it.remove();
                            entityToOwner.remove(e);
                            if (e.canTeleport(e.level(), player.level())) {
                                TeleportTransition transition = new TeleportTransition(
                                        player.level(),
                                        player.position(),
                                        Vec3.ZERO,
                                        e.getYRot(),
                                        e.getXRot(),
                                        TeleportTransition.DO_NOTHING
                                );
                                Entity moved = e.teleport(transition);
                                if (moved != null && !moved.isRemoved()) {
                                    moved.needsSync = true;
                                    moved.syncPosition = true;
                                    deferredRegistrations.add(new DeferredRegistration(playerUuid, moved));
                                }
                            }
                        } else {
                            snapMagnetEntityToPlayer(e, player);
                        }
                    }

                    if (entities.isEmpty()) {
                        mapIt.remove();
                    }
                }
            }
        } finally {
            isTickingMagnetDrops = false;
            if (!deferredRegistrations.isEmpty()) {
                List<DeferredRegistration> toFlush = new ArrayList<>(deferredRegistrations);
                deferredRegistrations.clear();
                for (DeferredRegistration reg : toFlush) {
                    registerMagnetDropInternal(reg.playerUuid, reg.entity, true);
                }
            }
        }
    }

    public static void registerMagnetDrop(ServerPlayer player, Entity drop) {
        registerMagnetDropInternal(player.getUUID(), drop, true);
    }

    private static void registerMagnetDropInternal(UUID playerUuid, Entity drop, boolean addTag) {
        if (drop == null || drop.isRemoved()) return;
        if (addTag) {
            drop.addTag(MAGNET_TAG_PREFIX + playerUuid);
        }
        Map<UUID, UnloadedDropRef> pendingForPlayer = pendingUnloadedDrops.get(playerUuid);
        if (pendingForPlayer != null) {
            pendingForPlayer.remove(drop.getUUID());
            if (pendingForPlayer.isEmpty()) {
                pendingUnloadedDrops.remove(playerUuid);
            }
        }
        if (isTickingMagnetDrops) {
            deferredRegistrations.add(new DeferredRegistration(playerUuid, drop));
            return;
        }
        UUID previousOwner = entityToOwner.put(drop, playerUuid);
        if (previousOwner != null && !previousOwner.equals(playerUuid)) {
            Set<Entity> prevSet = magnetDrops.get(previousOwner);
            if (prevSet != null) {
                prevSet.remove(drop);
                if (prevSet.isEmpty()) {
                    magnetDrops.remove(previousOwner);
                }
            }
        }
        magnetDrops.computeIfAbsent(playerUuid, k -> new ReferenceOpenHashSet<>()).add(drop);
    }

    private static UUID getMagnetOwnerFromTags(Entity entity) {
        Set<String> tags = entity.entityTags();
        if (tags.isEmpty()) {
            return null;
        }
        for (String tag : tags) {
            if (tag.startsWith(MAGNET_TAG_PREFIX)) {
                try {
                    return UUID.fromString(tag.substring(MAGNET_TAG_PREFIX.length()));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return null;
    }

    /**
     * Called from Mixins when an ItemEntity or ExperienceOrb merges into another entity so
     * magnet tracking transfers seamlessly to the surviving entity.
     */
    public static void onEntityMerged(Entity source, Entity target) {
        if (entityToOwner.isEmpty() && deferredRegistrations.isEmpty()) {
            return;
        }
        if (source == null || target == null || source == target || target.level().isClientSide()) {
            return;
        }
        UUID owner = entityToOwner.get(source);
        if (owner == null) {
            owner = getMagnetOwnerFromTags(source);
        }
        if (owner != null) {
            registerMagnetDropInternal(owner, target, true);
        }
    }

    // 1-by-1 Mining Logic
    private static class QueuedMineJob {
        final ServerLevel level;
        final ServerPlayer player;
        final Block targetBlock;
        final long[] blocks;
        final int length;
        int currentIndex = 0;
        // With damagePerBlock off the vein costs one durability point in total, like the all-at-once mode.
        boolean chargedForVein = false;

        QueuedMineJob(ServerLevel level, ServerPlayer player, Block targetBlock, long[] blocks, int length) {
            this.level = level;
            this.player = player;
            this.targetBlock = targetBlock;
            this.blocks = blocks;
            this.length = length;
        }
    }

    public static void queueOneByOne(ServerLevel level, ServerPlayer player, BlockPos startPos, Block targetBlock) {
        int limit = getEffectiveAutoMineLimit(targetBlock);
        long[] blocksCopy;
        int count;

        IS_MINING.set(true);
        try {
            count = collectVeinBlocks(level, startPos.getX(), startPos.getY(), startPos.getZ(), targetBlock, limit);
            blocksCopy = count > 0 ? Arrays.copyOf(BLOCKS_TO_BREAK_BUFFER.get(), count) : null;
        } finally {
            IS_MINING.set(false);
        }

        if (blocksCopy != null && count > 0) {
            QueuedMineJob job = new QueuedMineJob(level, player, targetBlock, blocksCopy, count);
            // Break the first block immediately so the player doesn't briefly clip inside it on teleport,
            // then mine the remaining blocks 1-by-1 on subsequent ticks.
            if (processOneBlock(job)) {
                activeMineJobs.offer(job);
            }
        }
    }

    private static void tickMineJobs() {
        if (activeMineJobs.isEmpty()) return;

        int jobsToProcess = activeMineJobs.size();
        for (int i = 0; i < jobsToProcess; i++) {
            QueuedMineJob job = activeMineJobs.poll();
            if (job == null) continue;
            if (processOneBlock(job)) {
                activeMineJobs.offer(job);
            }
        }
    }

    /**
     * Mines the next valid block in {@code job}. Returns {@code true} if the job still has blocks left.
     */
    private static boolean processOneBlock(QueuedMineJob job) {
        if (job.player.hasDisconnected() || !job.player.isAlive() || job.player.level() != job.level) {
            return false;
        }

        BlockPos pos = null;
        BlockState state = null;
        int targetGroupId = getBlockGroupId(job.targetBlock);
        while (job.currentIndex < job.length) {
            BlockPos candidate = BlockPos.of(job.blocks[job.currentIndex++]);
            BlockState candidateState = job.level.getBlockState(candidate);
            Block candBlock = candidateState.getBlock();
            if ((candBlock == job.targetBlock || (targetGroupId > 0 && getBlockGroupId(candBlock) == targetGroupId))
                    && !FarmGuard.isFarmBlock(job.level, candidate)) {
                pos = candidate;
                state = candidateState;
                break;
            }
        }
        if (pos == null) {
            return false;
        }

        if (!hasAutomineTool(job.player, state)) {
            job.player.sendOverlayMessage(Component.literal("§cAutomine stopped: tool changed or insufficient."));
            return false;
        }

        ItemStack mainHand = job.player.getMainHandItem();
        boolean isDamageable = mainHand.isDamageableItem();
        boolean preventToolBreak = VeinMinerConfig.get().preventToolBreak;
        boolean damagePerBlock = getMiningData(job.targetBlock).damagePerBlock;
        boolean isCreative = job.player.isCreative();
        boolean needsCharge = !isCreative && isDamageable && (damagePerBlock || !job.chargedForVein);

        int reserve = isDamageable ? VeinMinerConfig.get().effectiveDurabilityReserve(mainHand.getMaxDamage()) : 1;
        if (needsCharge && preventToolBreak && mainHand.getDamageValue() >= mainHand.getMaxDamage() - reserve) {
            job.player.sendOverlayMessage(Component.literal("§cAutomine stopped: tool durability reserve (" + reserve + ") reached!"));
            return false;
        }

        IS_MINING.set(true);
        VeinBatchState batch = BATCH_STATE.get();
        boolean capturingXp = false;
        try {
            BlockEntity be = state.hasBlockEntity() ? job.level.getBlockEntity(pos) : null;

            if (!isCreative) {
                batch.xpCaptureLevel = job.level;
                batch.capturedXp = 0L;
                activeXpCaptureLevel = job.level;
                capturingXp = true;

                List<ItemStack> drops = Block.getDrops(state, job.level, pos, be, job.player, mainHand);
                for (ItemStack drop : drops) {
                    if (!job.player.getInventory().add(drop)) {
                        ItemEntity dropEntity = job.player.drop(drop, false, Prediction.SERVER_ONLY);
                        if (dropEntity != null) {
                            prepareMagnetItem(job.player, dropEntity);
                        }
                    }
                }
                state.spawnAfterBreak(job.level, pos, mainHand, true, job.player);

                job.player.awardStat(Stats.BLOCK_MINED.get(state.getBlock()));
                job.player.causeFoodExhaustion(0.005F);
                if (needsCharge) {
                    mainHand.hurtAndBreak(1, job.player, EquipmentSlot.MAINHAND);
                    if (!damagePerBlock) {
                        job.chargedForVein = true;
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

            job.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            job.level.levelEvent(2001, pos, Block.getId(state));

            if (!isCreative && capturedXp > 0L) {
                spawnCapturedVeinXp(job.level, job.player, capturedXp);
            }
        } finally {
            if (capturingXp) {
                batch.xpCaptureLevel = null;
                batch.capturedXp = 0L;
                activeXpCaptureLevel = null;
            }
            IS_MINING.set(false);
        }

        return job.currentIndex < job.length;
    }
}
