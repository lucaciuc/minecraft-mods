package com.oresglow;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * Lock-free, thread-safe O(1) lookup tables for Sodium's multi-threaded ChunkBuilder workers.
 * Never mutates BlockStateBase.lightEmission or server/world light data.
 */
public final class OresglowCache {
    private static final Set<String> CUSTOM_OVERLAY_PATHS = Set.of(
            "diamond_ore", "deepslate_diamond_ore",
            "emerald_ore", "deepslate_emerald_ore",
            "gold_ore", "deepslate_gold_ore", "nether_gold_ore", "gilded_blackstone",
            "redstone_ore", "deepslate_redstone_ore",
            "lapis_ore", "deepslate_lapis_ore",
            "copper_ore", "deepslate_copper_ore",
            "iron_ore", "deepslate_iron_ore",
            "coal_ore", "deepslate_coal_ore",
            "nether_quartz_ore",
            "budding_amethyst",
            "ancient_debris"
    );

    private static volatile boolean[] activeGlow = new boolean[0];
    private static volatile boolean[] customOverlay = new boolean[0];
    private static volatile int[] radiantStrength = new int[0];
    private static volatile OresglowState.OreCategory[] categoryById = new OresglowState.OreCategory[0];

    private OresglowCache() {}

    public static void rebuild() {
        int maxId = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            int id = BuiltInRegistries.BLOCK.getId(block);
            if (id > maxId) {
                maxId = id;
            }
        }
        int len = maxId + 1;
        boolean[] glowTable = new boolean[len];
        boolean[] overlayTable = new boolean[len];
        int[] strengthTable = new int[len];
        OresglowState.OreCategory[] catTable = new OresglowState.OreCategory[len];

        int maxGlow = OresglowState.glowLevel;
        boolean realistic = OresglowState.realisticProfile;

        for (Block block : BuiltInRegistries.BLOCK) {
            int id = BuiltInRegistries.BLOCK.getId(block);
            if (id < 0 || id >= len) {
                continue;
            }
            var key = BuiltInRegistries.BLOCK.getKey(block);
            String path = key.getPath();
            if ("minecraft".equals(key.getNamespace()) && CUSTOM_OVERLAY_PATHS.contains(path)) {
                overlayTable[id] = true;
            }
            OresglowState.OreCategory cat = classify(path);
            catTable[id] = cat;
            if (cat != null && OresglowState.isCategoryEnabled(cat)) {
                glowTable[id] = true;
                strengthTable[id] = realistic ? Math.min(maxGlow, cat.moodRadiantCap) : maxGlow;
            }
        }

        // Atomic volatile publishes for Sodium background ChunkBuilder threads
        categoryById = catTable;
        customOverlay = overlayTable;
        radiantStrength = strengthTable;
        activeGlow = glowTable;
    }

    private static OresglowState.OreCategory classify(String path) {
        if (path.equals("diamond_ore") || path.equals("deepslate_diamond_ore")) {
            return OresglowState.OreCategory.DIAMOND;
        }
        if (path.equals("ancient_debris")) {
            return OresglowState.OreCategory.ANCIENT_DEBRIS;
        }
        if (path.equals("emerald_ore") || path.equals("deepslate_emerald_ore")) {
            return OresglowState.OreCategory.EMERALD;
        }
        if (path.equals("gold_ore") || path.equals("deepslate_gold_ore")
                || path.equals("nether_gold_ore") || path.equals("gilded_blackstone")) {
            return OresglowState.OreCategory.GOLD;
        }
        if (path.equals("iron_ore") || path.equals("deepslate_iron_ore")) {
            return OresglowState.OreCategory.IRON;
        }
        if (path.equals("redstone_ore") || path.equals("deepslate_redstone_ore")) {
            return OresglowState.OreCategory.REDSTONE;
        }
        if (path.equals("lapis_ore") || path.equals("deepslate_lapis_ore")) {
            return OresglowState.OreCategory.LAPIS;
        }
        if (path.equals("copper_ore") || path.equals("deepslate_copper_ore")) {
            return OresglowState.OreCategory.COPPER;
        }
        if (path.equals("coal_ore") || path.equals("deepslate_coal_ore")) {
            return OresglowState.OreCategory.COAL;
        }
        if (path.equals("nether_quartz_ore")) {
            return OresglowState.OreCategory.QUARTZ;
        }
        if (path.equals("budding_amethyst")) {
            return OresglowState.OreCategory.AMETHYST;
        }
        if (path.endsWith("_ore") || path.contains("_ore_")) {
            return OresglowState.OreCategory.OTHER;
        }
        return null;
    }

    public static boolean isGlowing(BlockState state) {
        if (!OresglowState.enabled || state == null) {
            return false;
        }
        boolean[] table = activeGlow;
        int id = BuiltInRegistries.BLOCK.getId(state.getBlock());
        return id >= 0 && id < table.length && table[id];
    }

    public static boolean hasCustomOverlay(BlockState state) {
        if (state == null) {
            return false;
        }
        boolean[] table = customOverlay;
        int id = BuiltInRegistries.BLOCK.getId(state.getBlock());
        return id >= 0 && id < table.length && table[id];
    }

    public static int getRadiantStrength(BlockState state) {
        if (!OresglowState.enabled || state == null) {
            return 0;
        }
        int[] table = radiantStrength;
        int id = BuiltInRegistries.BLOCK.getId(state.getBlock());
        return (id >= 0 && id < table.length) ? table[id] : 0;
    }

    public static OresglowState.OreCategory getCategory(BlockState state) {
        if (state == null) {
            return null;
        }
        OresglowState.OreCategory[] table = categoryById;
        int id = BuiltInRegistries.BLOCK.getId(state.getBlock());
        return (id >= 0 && id < table.length) ? table[id] : null;
    }

    public static int pickSparkleColor(BlockState state, RandomSource random) {
        OresglowState.OreCategory cat = getCategory(state);
        if (cat == null) {
            return 0xFFFFFF;
        }
        return random.nextInt(3) == 0 ? cat.particleColorB : cat.particleColorA;
    }

    /**
     * Raises the lower 16-bit block-light channel to at least (minBlockLevel << 4)
     * while preserving upper 16-bit sky-light precision untouched.
     */
    public static int raiseBlockLight(int packedLight, int minBlockLevel) {
        int targetLow = minBlockLevel << 4;
        int low = packedLight & 0xFFFF;
        if (low >= targetLow) {
            return packedLight;
        }
        return (packedLight & 0xFFFF0000) | targetLow;
    }
}
