package com.veinminer.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Caches sorted non-air block IDs, display names, and item icons on the client so
 * autocomplete typing and list filtering avoid scanning the entire block registry per keystroke.
 */
final class BlockRegistryCache {
    private static int cachedRegistrySize = -1;
    private static String cachedLanguage = "";
    private static String[] sortedNonAirIds = new String[0];
    private static final Map<String, String> FRIENDLY_NAMES = new HashMap<>();
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private BlockRegistryCache() {
    }

    static boolean isAirBlockId(String fullId) {
        return fullId.equals("minecraft:air")
                || fullId.equals("minecraft:cave_air")
                || fullId.equals("minecraft:void_air");
    }

    static String[] getSortedNonAirBlockIds() {
        int currentSize = BuiltInRegistries.BLOCK.size();
        if (currentSize == cachedRegistrySize && sortedNonAirIds.length > 0) {
            return sortedNonAirIds;
        }
        List<String> list = new ArrayList<>(currentSize);
        for (Identifier id : BuiltInRegistries.BLOCK.keySet()) {
            String fullId = id.toString();
            if (!isAirBlockId(fullId)) {
                list.add(fullId);
            }
        }
        String[] arr = list.toArray(new String[0]);
        Arrays.sort(arr);
        sortedNonAirIds = arr;
        cachedRegistrySize = currentSize;
        FRIENDLY_NAMES.clear();
        ICONS.clear();
        return sortedNonAirIds;
    }

    /** Refreshes cached display names if the active Minecraft language changed (call once per screen init). */
    static void refreshLanguage() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getLanguageManager() != null) {
            String lang = mc.getLanguageManager().getSelected();
            if (lang != null && !lang.equals(cachedLanguage)) {
                cachedLanguage = lang;
                FRIENDLY_NAMES.clear();
            }
        }
    }

    static String friendlyName(String blockId) {
        String cached = FRIENDLY_NAMES.get(blockId);
        if (cached != null) return cached;
        Identifier loc = Identifier.tryParse(blockId);
        String name = blockId;
        if (loc != null && BuiltInRegistries.BLOCK.containsKey(loc)) {
            Block b = BuiltInRegistries.BLOCK.get(loc).map(ref -> ref.value()).orElse(null);
            if (b != null) {
                name = b.getName().getString();
            }
        }
        FRIENDLY_NAMES.put(blockId, name);
        return name;
    }

    static ItemStack iconFor(String blockId) {
        ItemStack cached = ICONS.get(blockId);
        if (cached != null) return cached;
        Identifier loc = Identifier.tryParse(blockId);
        ItemStack stack = ItemStack.EMPTY;
        if (loc != null && BuiltInRegistries.BLOCK.containsKey(loc)) {
            Block b = BuiltInRegistries.BLOCK.get(loc).map(ref -> ref.value()).orElse(null);
            if (b != null) {
                Item item = b.asItem();
                if (item != Items.AIR) {
                    stack = new ItemStack(item);
                }
            }
        }
        ICONS.put(blockId, stack);
        return stack;
    }
}
