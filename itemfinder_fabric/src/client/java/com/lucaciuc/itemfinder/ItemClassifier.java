package com.lucaciuc.itemfinder;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;

import java.util.IdentityHashMap;

/**
 * Zero-allocation O(1) classifier for ground items using IdentityHashMap lookup + DataComponent checks.
 */
public final class ItemClassifier {
    public static final int CAT_JUNK = 0;
    public static final int CAT_COMMON = 1;
    public static final int CAT_RESOURCE = 2;
    public static final int CAT_FOOD = 3;
    public static final int CAT_GEAR = 4;
    public static final int CAT_UNCOMMON = 5;
    public static final int CAT_RARE = 6;
    public static final int CAT_EPIC = 7;

    // Front (exposed) ARGB colors
    public static final int[] FRONT_COLORS = {
            0xB8DDE8F5, // JUNK: soft gray-white
            0xCCEDF4FF, // COMMON: clean white
            0xE0FFAA44, // RESOURCE: warm amber
            0xE066EE88, // FOOD: fresh emerald-green
            0xE862C0FF, // GEAR: sky blue
            0xF0FFD040, // UNCOMMON / ENCHANTED: radiant gold
            0xF038EEFF, // RARE / DIAMOND / NETHERITE: electric cyan
            0xF0F066FF  // EPIC: bright magenta
    };

    // Reversed-Z occluded (behind walls) ARGB colors
    public static final int[] PEEK_COLORS = {
            0x3E8899AA, // JUNK
            0x4A9AB0C8, // COMMON
            0x54C87822, // RESOURCE
            0x5438AA58, // FOOD
            0x5C3888CC, // GEAR
            0x72D49820, // UNCOMMON
            0x7618B8E0, // RARE
            0x78B838E8  // EPIC
    };

    private static final IdentityHashMap<Item, Integer> BASE_CATEGORY = new IdentityHashMap<>(128);

    static {
        // Explicit Epic / Rare valuables
        put(CAT_RARE,
                Items.DIAMOND, Items.DIAMOND_BLOCK,
                Items.NETHERITE_INGOT, Items.NETHERITE_SCRAP, Items.NETHERITE_BLOCK, Items.ANCIENT_DEBRIS,
                Items.NETHER_STAR, Items.TOTEM_OF_UNDYING, Items.ELYTRA, Items.BEACON,
                Items.HEAVY_CORE, Items.TRIDENT, Items.HEART_OF_THE_SEA,
                Items.ENCHANTED_GOLDEN_APPLE, Items.WITHER_SKELETON_SKULL
        );

        // High-value Uncommon drops
        put(CAT_UNCOMMON,
                Items.EMERALD, Items.EMERALD_BLOCK,
                Items.GOLD_INGOT, Items.GOLD_BLOCK, Items.RAW_GOLD, Items.RAW_GOLD_BLOCK,
                Items.GOLDEN_APPLE, Items.ENCHANTED_BOOK, Items.EXPERIENCE_BOTTLE,
                Items.NAUTILUS_SHELL, Items.SHULKER_SHELL, Items.BREEZE_ROD, Items.ECHO_SHARD,
                Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE
        );

        // Useful cave/mob resources
        put(CAT_RESOURCE,
                Items.IRON_INGOT, Items.RAW_IRON, Items.IRON_BLOCK, Items.RAW_IRON_BLOCK,
                Items.COPPER_INGOT, Items.RAW_COPPER,
                Items.LAPIS_LAZULI, Items.REDSTONE, Items.QUARTZ, Items.AMETHYST_SHARD, Items.COAL,
                Items.ENDER_PEARL, Items.BLAZE_ROD, Items.GHAST_TEAR,
                Items.SLIME_BALL, Items.GLOWSTONE_DUST, Items.OBSIDIAN, Items.CRYING_OBSIDIAN, Items.SPONGE
        );

        // Common terrain/mob clutter hidden by "Hide Junk"
        put(CAT_JUNK,
                Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.STONE, Items.DEEPSLATE,
                Items.DIRT, Items.COARSE_DIRT, Items.GRAVEL, Items.SAND, Items.RED_SAND,
                Items.NETHERRACK, Items.ANDESITE, Items.DIORITE, Items.GRANITE,
                Items.TUFF, Items.CALCITE, Items.BASALT, Items.BLACKSTONE,
                Items.END_STONE, Items.SOUL_SAND, Items.SOUL_SOIL,
                Items.MOSS_BLOCK, Items.MUD, Items.MAGMA_BLOCK,
                Items.ROTTEN_FLESH, Items.POISONOUS_POTATO, Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS,
                Items.STICK, Items.FLINT, Items.BONE, Items.STRING, Items.SPIDER_EYE,
                Items.FEATHER, Items.SNOWBALL, Items.EGG, Items.GLASS_BOTTLE
        );
    }

    private static void put(int cat, Item... items) {
        for (Item item : items) {
            BASE_CATEGORY.put(item, cat);
        }
    }

    private ItemClassifier() {
    }

    public static int classify(ItemStack stack) {
        if (stack.isEmpty()) return CAT_COMMON;

        Rarity rarity = stack.getRarity();
        if (rarity == Rarity.EPIC) return CAT_EPIC;

        int cat = BASE_CATEGORY.getOrDefault(stack.getItem(), -1);
        if (rarity == Rarity.RARE && cat < CAT_RARE) return CAT_RARE;
        if (cat == CAT_RARE) return CAT_RARE;

        // Shulker boxes / bundles containing items always stand out
        if (stack.has(DataComponents.CONTAINER)) return CAT_UNCOMMON;
        if (stack.isEnchanted()) return CAT_UNCOMMON;
        if (rarity == Rarity.UNCOMMON && cat < CAT_UNCOMMON) return CAT_UNCOMMON;
        if (cat >= 0) return cat;

        if (stack.has(DataComponents.TOOL)
                || stack.has(DataComponents.WEAPON)
                || stack.has(DataComponents.PIERCING_WEAPON)
                || stack.has(DataComponents.KINETIC_WEAPON)
                || stack.has(DataComponents.EQUIPPABLE)
                || stack.isDamageableItem()) {
            return CAT_GEAR;
        }
        if (stack.has(DataComponents.FOOD) || stack.has(DataComponents.POTION_CONTENTS)) {
            return CAT_FOOD;
        }
        return CAT_COMMON;
    }

    public static boolean isValuable(int cat) {
        return cat >= CAT_GEAR;
    }

    public static boolean passesFilter(int cat, ItemFinderConfig.FilterMode filter) {
        return switch (filter) {
            case ALL -> true;
            case HIDE_JUNK -> cat != CAT_JUNK;
            case VALUABLE_ONLY -> cat >= CAT_GEAR;
        };
    }

    public static int resolveFrontColor(int cat, ItemFinderConfig.ColorMode mode) {
        return switch (mode) {
            case SMART -> FRONT_COLORS[cat];
            case CYAN -> 0xEB38EEFF;
            case GOLD -> 0xEBFFCC33;
            case WHITE -> 0xEBEEF6FF;
        };
    }

    public static int resolvePeekColor(int cat, ItemFinderConfig.ColorMode mode) {
        return switch (mode) {
            case SMART -> PEEK_COLORS[cat];
            case CYAN -> 0x6218B8E0;
            case GOLD -> 0x62D49422;
            case WHITE -> 0x55A8BED4;
        };
    }
}
