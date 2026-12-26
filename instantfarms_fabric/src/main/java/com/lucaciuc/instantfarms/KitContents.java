package com.lucaciuc.instantfarms;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers on a packed up kit which starter items and animals the player had taken out of the farm.
 * They are missing when the kit is placed again, so packing up never copies them.
 */
final class KitContents {
    private static final String KEY = "instantfarms_missing";

    private KitContents() {
    }

    static String key(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    static String key(EntityType<?> type) {
        return "entity/" + EntityType.getKey(type);
    }

    static Map<String, Integer> missing(ItemStack kit) {
        Map<String, Integer> out = new LinkedHashMap<>();
        CustomData data = kit.get(DataComponents.CUSTOM_DATA);
        if (data == null) return out;
        CompoundTag tag = data.copyTag().getCompoundOrEmpty(KEY);
        for (String k : tag.keySet()) {
            int n = tag.getIntOr(k, 0);
            if (n > 0) out.put(k, n);
        }
        return out;
    }

    static void setMissing(ItemStack kit, Map<String, Integer> missing) {
        if (missing.isEmpty()) return;
        CompoundTag tag = new CompoundTag();
        missing.forEach(tag::putInt);
        CompoundTag root = new CompoundTag();
        root.put(KEY, tag);
        kit.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    /** Takes up to {@code wanted} off the missing count of {@code key} and returns how many are missing. */
    static int take(Map<String, Integer> missing, String key, int wanted) {
        int gone = Math.min(wanted, missing.getOrDefault(key, 0));
        if (gone > 0) missing.merge(key, -gone, Integer::sum);
        return gone;
    }

    static String describe(String key) {
        String id = key.startsWith("entity/") ? key.substring(7) : key;
        return id.substring(id.indexOf(':') + 1).replace('_', ' ');
    }
}
