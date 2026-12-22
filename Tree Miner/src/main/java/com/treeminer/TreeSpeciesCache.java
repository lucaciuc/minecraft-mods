package com.treeminer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Right-sized, zero-allocation O(1) registry metadata table packing block flags and integer species IDs
 * into a single {@code int[]} (~4.4 KB for vanilla Minecraft, resident in CPU L1 cache).
 * <p>
 * Handles all vanilla &amp; modded tree edge cases: Azalea oak trunks, Jungle bushes, Pale Oak Creaking Hearts,
 * Mangrove roots, Nether fungi Shroomlights, and Giant Red/Brown Mushrooms.
 */
public final class TreeSpeciesCache {
    public static final int SPECIES_NONE = 0;
    public static final int SPECIES_OAK = 1;
    public static final int SPECIES_SPRUCE = 2;
    public static final int SPECIES_BIRCH = 3;
    public static final int SPECIES_JUNGLE = 4;
    public static final int SPECIES_ACACIA = 5;
    public static final int SPECIES_CHERRY = 6;
    public static final int SPECIES_DARK_OAK = 7;
    public static final int SPECIES_PALE_OAK = 8;
    public static final int SPECIES_MANGROVE = 9;
    public static final int SPECIES_CRIMSON = 10;
    public static final int SPECIES_WARPED = 11;
    public static final int SPECIES_POPLAR = 12;
    public static final int SPECIES_RED_MUSHROOM = 13;
    public static final int SPECIES_BROWN_MUSHROOM = 14;
    public static final int FIRST_MODDED_SPECIES = 15;

    // Bit layout inside BLOCK_META[blockId]
    private static final int INIT_BIT = 1 << 31;
    public static final int FLAG_LOG = 1 << 0;
    public static final int FLAG_LEAF = 1 << 1;
    public static final int FLAG_NATURAL_SOIL = 1 << 2;
    public static final int FLAG_MANGROVE_ROOTS = 1 << 3;
    public static final int FLAG_CREAKING_HEART = 1 << 4;
    public static final int FLAG_SHROOMLIGHT = 1 << 5;
    public static final int FLAG_AZALEA_LEAF = 1 << 6;
    public static final int FLAG_MODDED_NAMESPACE = 1 << 7;
    public static final int FLAG_MAY_BE_POI = 1 << 8;
    public static final int FLAG_REQUIRES_GIANT_2X2 = 1 << 9;
    public static final int FLAG_MUSHROOM_STEM = 1 << 10;
    public static final int FLAG_RED_MUSHROOM_CAP = 1 << 11;
    public static final int FLAG_BROWN_MUSHROOM_CAP = 1 << 12;
    private static final int SPECIES_SHIFT = 16;
    private static final int SPECIES_MASK = 0xFFF;

    // Bit layout inside ITEM_SAPLING_META[itemId]
    public static final int ITEM_FLAG_SAPLING = 1 << 0;
    public static final int ITEM_FLAG_AZALEA_BUSH = 1 << 1;

    private static final String[] TRUNK_SUFFIXES = {"_log", "_wood", "_stem", "_hyphae"};

    private static int[] BLOCK_META = new int[0];
    private static int[] ITEM_SAPLING_META = new int[0];

    private static final Object SPECIES_LOCK = new Object();
    private static final Map<String, Integer> MODDED_SPECIES_IDS = new HashMap<>();
    private static String[] MODDED_SPECIES_NAMES = new String[32];
    private static boolean[] MODDED_SPECIES_HAS_LOG = new boolean[32];
    private static int nextModdedSpeciesId = FIRST_MODDED_SPECIES;

    private static volatile Block cachedCreakingHeart = null;
    private static volatile Block cachedMangroveRoots = null;
    private static volatile boolean specialBlocksResolved = false;

    private TreeSpeciesCache() {
    }

    public static void invalidate() {
        Arrays.fill(BLOCK_META, 0);
        Arrays.fill(ITEM_SAPLING_META, 0);
        synchronized (SPECIES_LOCK) {
            MODDED_SPECIES_IDS.clear();
            Arrays.fill(MODDED_SPECIES_NAMES, null);
            Arrays.fill(MODDED_SPECIES_HAS_LOG, false);
            nextModdedSpeciesId = FIRST_MODDED_SPECIES;
        }
        specialBlocksResolved = false;
    }

    private static void ensureSpecialBlocks() {
        if (specialBlocksResolved) return;
        cachedCreakingHeart = resolveBlock("minecraft:creaking_heart");
        cachedMangroveRoots = resolveBlock("minecraft:mangrove_roots");
        specialBlocksResolved = true;
    }

    private static Block resolveBlock(String idStr) {
        Identifier id = Identifier.tryParse(idStr);
        if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
            return BuiltInRegistries.BLOCK.get(id).map(ref -> ref.value()).orElse(null);
        }
        return null;
    }

    public static Block getCreakingHeartBlock() {
        ensureSpecialBlocks();
        return cachedCreakingHeart;
    }

    public static Block getMangroveRootsBlock() {
        ensureSpecialBlocks();
        return cachedMangroveRoots;
    }

    public static int getBlockMeta(Block block) {
        int id = BuiltInRegistries.BLOCK.getId(block);
        if (id < 0) return computeBlockMeta(block);
        int[] table = BLOCK_META;
        if (id >= table.length) {
            int newSize = Math.max(BuiltInRegistries.BLOCK.size() + 128, id + 128);
            table = Arrays.copyOf(table, newSize);
            BLOCK_META = table;
        }
        int meta = table[id];
        if (meta == 0) {
            meta = computeBlockMeta(block);
            table[id] = meta;
        }
        return meta;
    }

    public static boolean isLog(Block block) {
        return (getBlockMeta(block) & FLAG_LOG) != 0;
    }

    public static boolean isLog(BlockState state) {
        return (getBlockMeta(state.getBlock()) & FLAG_LOG) != 0;
    }

    /** True for logs or (when huge mushroom harvesting is active) {@code minecraft:mushroom_stem}. */
    public static boolean isLogOrMushroomStem(Block block) {
        int meta = getBlockMeta(block);
        return (meta & FLAG_LOG) != 0 || ((meta & FLAG_MUSHROOM_STEM) != 0 && TreeMinerConfig.get().harvestHugeMushrooms);
    }

    public static boolean isMushroomStem(Block block) {
        return (getBlockMeta(block) & FLAG_MUSHROOM_STEM) != 0;
    }

    public static boolean isLeaf(Block block) {
        return (getBlockMeta(block) & FLAG_LEAF) != 0;
    }

    public static boolean isLeaf(BlockState state) {
        return (getBlockMeta(state.getBlock()) & FLAG_LEAF) != 0;
    }

    public static boolean isNaturalSoil(Block block) {
        return (getBlockMeta(block) & FLAG_NATURAL_SOIL) != 0;
    }

    public static boolean isNaturalSoil(BlockState state) {
        return (getBlockMeta(state.getBlock()) & FLAG_NATURAL_SOIL) != 0;
    }

    public static boolean isMangroveRoots(Block block) {
        return (getBlockMeta(block) & FLAG_MANGROVE_ROOTS) != 0;
    }

    public static boolean isCreakingHeart(Block block) {
        return (getBlockMeta(block) & FLAG_CREAKING_HEART) != 0;
    }

    public static boolean isShroomlight(Block block) {
        return (getBlockMeta(block) & FLAG_SHROOMLIGHT) != 0;
    }

    public static boolean isAzaleaLeaf(Block block) {
        return (getBlockMeta(block) & FLAG_AZALEA_LEAF) != 0;
    }

    public static boolean mayBePoi(Block block) {
        return (getBlockMeta(block) & FLAG_MAY_BE_POI) != 0;
    }

    public static boolean requiresGiant2x2(int speciesId) {
        return speciesId == SPECIES_DARK_OAK || speciesId == SPECIES_PALE_OAK;
    }

    /** Only species that actually grow from 2x2 saplings should search for a 2x2 replant footprint. */
    public static boolean canGrowAsGiant2x2(int speciesId) {
        return speciesId == SPECIES_SPRUCE
                || speciesId == SPECIES_JUNGLE
                || speciesId == SPECIES_DARK_OAK
                || speciesId == SPECIES_PALE_OAK
                || speciesId >= FIRST_MODDED_SPECIES;
    }

    public static boolean isNetherFungusSpecies(int speciesId) {
        return speciesId == SPECIES_CRIMSON || speciesId == SPECIES_WARPED;
    }

    public static boolean isHugeMushroomSpecies(int speciesId) {
        return speciesId == SPECIES_RED_MUSHROOM || speciesId == SPECIES_BROWN_MUSHROOM;
    }

    public static int speciesIdOf(Block block) {
        return (getBlockMeta(block) >>> SPECIES_SHIFT) & SPECIES_MASK;
    }

    public static boolean isPersistentLeaf(BlockState state) {
        return state.hasProperty(BlockStateProperties.PERSISTENT)
                && state.getValue(BlockStateProperties.PERSISTENT);
    }

    /**
     * Resolves whether a {@code minecraft:mushroom_stem} belongs to a Huge Red or Huge Brown Mushroom
     * by inspecting the cap block above the top of the stem.
     */
    public static int resolveMushroomSpecies(Level level, long[] logs, int count) {
        if (count <= 0) return SPECIES_NONE;
        int maxY = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            int y = BlockPos.getY(logs[i]);
            if (y > maxY) maxY = y;
        }
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        LevelChunk cachedChunk = null;
        long cachedChunkKey = Long.MIN_VALUE;
        int redVotes = 0;
        int brownVotes = 0;
        for (int i = 0; i < count; i++) {
            long p = logs[i];
            int y = BlockPos.getY(p);
            if (y < maxY - 1) continue;
            int x = BlockPos.getX(p);
            int z = BlockPos.getZ(p);
            int cx = x >> 4, cz = z >> 4;
            long ck = ChunkPos.pack(cx, cz);
            if (ck != cachedChunkKey) {
                cachedChunk = level.getChunkSource().getChunkNow(cx, cz);
                cachedChunkKey = ck;
            }
            if (cachedChunk == null) continue;
            // Check directly above and 4 horizontal sides near stem top
            for (int d = 0; d < 5; d++) {
                int nx = x + (d == 1 ? -1 : d == 2 ? 1 : 0);
                int ny = y + (d == 0 ? 1 : 0);
                int nz = z + (d == 3 ? -1 : d == 4 ? 1 : 0);
                mut.set(nx, ny, nz);
                LevelChunk c = ((nx >> 4) == cx && (nz >> 4) == cz) ? cachedChunk : level.getChunkSource().getChunkNow(nx >> 4, nz >> 4);
                if (c == null) continue;
                int meta = getBlockMeta(c.getBlockState(mut).getBlock());
                if ((meta & FLAG_RED_MUSHROOM_CAP) != 0) redVotes++;
                else if ((meta & FLAG_BROWN_MUSHROOM_CAP) != 0) brownVotes++;
            }
        }
        if (redVotes == 0 && brownVotes == 0) return SPECIES_NONE;
        return redVotes >= brownVotes ? SPECIES_RED_MUSHROOM : SPECIES_BROWN_MUSHROOM;
    }

    /**
     * Zero-allocation O(1) species leaf/cap match.
     */
    public static boolean matchesLeafForSpecies(Block leafBlock, int trunkSpeciesId) {
        int meta = getBlockMeta(leafBlock);
        if (trunkSpeciesId == SPECIES_RED_MUSHROOM) {
            return (meta & FLAG_RED_MUSHROOM_CAP) != 0;
        }
        if (trunkSpeciesId == SPECIES_BROWN_MUSHROOM) {
            return (meta & FLAG_BROWN_MUSHROOM_CAP) != 0;
        }
        if ((meta & FLAG_LEAF) == 0) return false;
        if (trunkSpeciesId == SPECIES_NONE) return true;

        int leafSpecies = (meta >>> SPECIES_SHIFT) & SPECIES_MASK;
        if (leafSpecies == trunkSpeciesId) {
            return true;
        }
        if (trunkSpeciesId >= FIRST_MODDED_SPECIES && (meta & FLAG_MODDED_NAMESPACE) != 0) {
            if (leafSpecies < FIRST_MODDED_SPECIES) {
                return leafSpecies == SPECIES_NONE;
            }
            int idx = leafSpecies - FIRST_MODDED_SPECIES;
            boolean leafBelongsToOtherLog = idx >= 0 && idx < MODDED_SPECIES_HAS_LOG.length && MODDED_SPECIES_HAS_LOG[idx];
            if (!leafBelongsToOtherLog) {
                return true;
            }
            String trunkName = getModdedSpeciesName(trunkSpeciesId);
            String leafName = getModdedSpeciesName(leafSpecies);
            return trunkName != null && leafName != null && leafName.contains(trunkName);
        }
        return false;
    }

    public static int getItemSaplingMeta(Item item) {
        int id = BuiltInRegistries.ITEM.getId(item);
        if (id < 0) return computeItemSaplingMeta(item);
        int[] table = ITEM_SAPLING_META;
        if (id >= table.length) {
            int newSize = Math.max(BuiltInRegistries.ITEM.size() + 128, id + 128);
            table = Arrays.copyOf(table, newSize);
            ITEM_SAPLING_META = table;
        }
        int meta = table[id];
        if (meta == 0) {
            meta = computeItemSaplingMeta(item);
            table[id] = meta;
        }
        return meta;
    }

    public static boolean isSaplingOf(ItemStack stack, int speciesId, boolean azaleaOnly) {
        if (stack.isEmpty()) return false;
        int meta = getItemSaplingMeta(stack.getItem());
        if ((meta & ITEM_FLAG_SAPLING) == 0) return false;
        boolean isAzaleaBush = (meta & ITEM_FLAG_AZALEA_BUSH) != 0;
        if (azaleaOnly) {
            return isAzaleaBush;
        }
        if (isAzaleaBush) {
            return false;
        }
        if (speciesId == SPECIES_NONE) return true;
        int itemSpecies = (meta >>> SPECIES_SHIFT) & SPECIES_MASK;
        return itemSpecies == speciesId;
    }

    private static int knownSpeciesId(String name) {
        return switch (name) {
            case "oak" -> SPECIES_OAK;
            case "spruce" -> SPECIES_SPRUCE;
            case "birch" -> SPECIES_BIRCH;
            case "jungle" -> SPECIES_JUNGLE;
            case "acacia" -> SPECIES_ACACIA;
            case "cherry" -> SPECIES_CHERRY;
            case "dark_oak" -> SPECIES_DARK_OAK;
            case "pale_oak" -> SPECIES_PALE_OAK;
            case "mangrove" -> SPECIES_MANGROVE;
            case "crimson" -> SPECIES_CRIMSON;
            case "warped" -> SPECIES_WARPED;
            case "poplar" -> SPECIES_POPLAR;
            default -> SPECIES_NONE;
        };
    }

    private static int internSpecies(String name, boolean fromLog) {
        if (name == null || name.isEmpty()) return SPECIES_NONE;
        int known = knownSpeciesId(name);
        if (known != SPECIES_NONE) return known;
        synchronized (SPECIES_LOCK) {
            Integer existing = MODDED_SPECIES_IDS.get(name);
            if (existing != null) {
                if (fromLog) {
                    int idx = existing - FIRST_MODDED_SPECIES;
                    if (idx >= 0 && idx < MODDED_SPECIES_HAS_LOG.length) {
                        MODDED_SPECIES_HAS_LOG[idx] = true;
                    }
                }
                return existing;
            }
            if (nextModdedSpeciesId >= SPECIES_MASK) {
                return SPECIES_NONE;
            }
            int assigned = nextModdedSpeciesId++;
            MODDED_SPECIES_IDS.put(name, assigned);
            int idx = assigned - FIRST_MODDED_SPECIES;
            if (idx >= MODDED_SPECIES_NAMES.length) {
                MODDED_SPECIES_NAMES = Arrays.copyOf(MODDED_SPECIES_NAMES, MODDED_SPECIES_NAMES.length * 2);
                MODDED_SPECIES_HAS_LOG = Arrays.copyOf(MODDED_SPECIES_HAS_LOG, MODDED_SPECIES_HAS_LOG.length * 2);
            }
            MODDED_SPECIES_NAMES[idx] = name;
            MODDED_SPECIES_HAS_LOG[idx] = fromLog;
            return assigned;
        }
    }

    private static String getModdedSpeciesName(int speciesId) {
        int idx = speciesId - FIRST_MODDED_SPECIES;
        String[] names = MODDED_SPECIES_NAMES;
        return (idx >= 0 && idx < names.length) ? names[idx] : null;
    }

    private static int computeBlockMeta(Block block) {
        int meta = INIT_BIT;
        BlockState def = block.defaultBlockState();
        Identifier key = BuiltInRegistries.BLOCK.getKey(block);
        String namespace = key.getNamespace();
        String path = key.getPath().toLowerCase(Locale.ROOT);

        if (!"minecraft".equals(namespace)) {
            meta |= FLAG_MODDED_NAMESPACE;
        }

        boolean isLogVal = def.is(BlockTags.LOGS) || TreeMinerConfig.isTrunkName(path);
        boolean isLeafVal = def.is(BlockTags.LEAVES) || def.is(BlockTags.WART_BLOCKS);

        if (isLogVal) meta |= FLAG_LOG;
        if (isLeafVal) meta |= FLAG_LEAF;

        if ("minecraft".equals(namespace)) {
            if ("mangrove_roots".equals(path)) meta |= FLAG_MANGROVE_ROOTS;
            else if ("creaking_heart".equals(path)) meta |= FLAG_CREAKING_HEART;
            else if ("shroomlight".equals(path)) meta |= FLAG_SHROOMLIGHT;
            else if ("azalea_leaves".equals(path) || "flowering_azalea_leaves".equals(path)) meta |= FLAG_AZALEA_LEAF;
            else if ("mushroom_stem".equals(path)) meta |= FLAG_MUSHROOM_STEM;
            else if ("red_mushroom_block".equals(path)) meta |= FLAG_RED_MUSHROOM_CAP;
            else if ("brown_mushroom_block".equals(path)) meta |= FLAG_BROWN_MUSHROOM_CAP;
        }

        if (!isLogVal && !isLeafVal
                && (meta & (FLAG_MANGROVE_ROOTS | FLAG_CREAKING_HEART | FLAG_SHROOMLIGHT
                | FLAG_MUSHROOM_STEM | FLAG_RED_MUSHROOM_CAP | FLAG_BROWN_MUSHROOM_CAP)) == 0
                && isNaturalSoilBlock(def, path)) {
            meta |= FLAG_NATURAL_SOIL;
        }

        int speciesId = SPECIES_NONE;
        if (isLogVal) {
            String stripped = path.startsWith("stripped_") ? path.substring("stripped_".length()) : path;
            for (String suffix : TRUNK_SUFFIXES) {
                if (stripped.endsWith(suffix)) {
                    speciesId = internSpecies(stripped.substring(0, stripped.length() - suffix.length()), true);
                    break;
                }
            }
        } else if (isLeafVal) {
            speciesId = classifyLeafSpecies(path);
        } else if ((meta & FLAG_RED_MUSHROOM_CAP) != 0) {
            speciesId = SPECIES_RED_MUSHROOM;
        } else if ((meta & FLAG_BROWN_MUSHROOM_CAP) != 0) {
            speciesId = SPECIES_BROWN_MUSHROOM;
        }

        if (speciesId == SPECIES_DARK_OAK || speciesId == SPECIES_PALE_OAK) {
            meta |= FLAG_REQUIRES_GIANT_2X2;
        }
        meta |= (speciesId & SPECIES_MASK) << SPECIES_SHIFT;

        List<BlockState> states = block.getStateDefinition().getPossibleStates();
        for (int i = 0; i < states.size(); i++) {
            if (PoiTypes.forState(states.get(i)).isPresent()) {
                meta |= FLAG_MAY_BE_POI;
                break;
            }
        }
        return meta;
    }

    private static int classifyLeafSpecies(String leafPath) {
        if ("oak_leaves".equals(leafPath) || "azalea_leaves".equals(leafPath) || "flowering_azalea_leaves".equals(leafPath)) {
            return SPECIES_OAK;
        }
        if ("nether_wart_block".equals(leafPath)) return SPECIES_CRIMSON;
        if ("warped_wart_block".equals(leafPath)) return SPECIES_WARPED;
        if ("poplar_leaves".equals(leafPath) || leafPath.endsWith("_poplar_leaves")) return SPECIES_POPLAR;
        if (leafPath.endsWith("_leaves")) {
            return internSpecies(leafPath.substring(0, leafPath.length() - "_leaves".length()), false);
        }
        if (leafPath.endsWith("_wart_block")) {
            return internSpecies(leafPath.substring(0, leafPath.length() - "_wart_block".length()), false);
        }
        return SPECIES_NONE;
    }

    private static boolean isNaturalSoilBlock(BlockState def, String path) {
        if (def.isAir() || !def.getFluidState().isEmpty()) return false;
        if (def.is(BlockTags.DIRT)
                || def.is(BlockTags.SAND)
                || def.is(BlockTags.BASE_STONE_OVERWORLD)
                || def.is(BlockTags.BASE_STONE_NETHER)
                || def.is(BlockTags.NYLIUM)
                || def.is(BlockTags.TERRACOTTA)) {
            return true;
        }
        return switch (path) {
            case "mud", "muddy_mangrove_roots", "clay", "gravel", "farmland",
                    "moss_block", "pale_moss_block", "mycelium", "podzol", "rooted_dirt", "coarse_dirt",
                    "soul_sand", "soul_soil", "snow_block", "end_stone",
                    "ice", "packed_ice", "blue_ice", "calcite", "dripstone_block" -> true;
            default -> false;
        };
    }

    private static int computeItemSaplingMeta(Item item) {
        int meta = INIT_BIT;
        if (!(item instanceof BlockItem blockItem)) {
            return meta;
        }
        Identifier key = BuiltInRegistries.ITEM.getKey(item);
        String path = key.getPath().toLowerCase(Locale.ROOT);

        if ("minecraft".equals(key.getNamespace())) {
            if ("azalea".equals(path) || "flowering_azalea".equals(path)) {
                meta |= ITEM_FLAG_SAPLING | ITEM_FLAG_AZALEA_BUSH | ((SPECIES_OAK & SPECIES_MASK) << SPECIES_SHIFT);
                return meta;
            }
            if ("red_mushroom".equals(path)) {
                meta |= ITEM_FLAG_SAPLING | ((SPECIES_RED_MUSHROOM & SPECIES_MASK) << SPECIES_SHIFT);
                return meta;
            }
            if ("brown_mushroom".equals(path)) {
                meta |= ITEM_FLAG_SAPLING | ((SPECIES_BROWN_MUSHROOM & SPECIES_MASK) << SPECIES_SHIFT);
                return meta;
            }
        }

        boolean isSapling = blockItem.getBlock().defaultBlockState().is(BlockTags.SAPLINGS)
                || path.endsWith("_sapling")
                || path.endsWith("_fungus")
                || path.endsWith("_propagule");
        if (!isSapling) {
            return meta;
        }

        meta |= ITEM_FLAG_SAPLING;
        int speciesId = SPECIES_NONE;
        if ("mangrove_propagule".equals(path)) {
            speciesId = SPECIES_MANGROVE;
        } else if (path.endsWith("_sapling")) {
            speciesId = internSpecies(path.substring(0, path.length() - "_sapling".length()), false);
        } else if (path.endsWith("_fungus")) {
            speciesId = internSpecies(path.substring(0, path.length() - "_fungus".length()), false);
        } else if (path.endsWith("_propagule")) {
            speciesId = internSpecies(path.substring(0, path.length() - "_propagule".length()), false);
        }
        meta |= (speciesId & SPECIES_MASK) << SPECIES_SHIFT;
        return meta;
    }
}
