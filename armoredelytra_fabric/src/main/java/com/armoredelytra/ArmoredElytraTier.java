package com.armoredelytra;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;

/**
 * All 7 vanilla armor tiers supported for Armored Elytra combining, complete with
 * bespoke 3D equipment assets (humanoid chestplate + matching 3D armored wings) and
 * custom combined item models (intact & broken).
 */
public enum ArmoredElytraTier {
    LEATHER("leather", Items.LEATHER_CHESTPLATE, Items.LEATHER, "Leather", "Armored Leather Elytra"),
    COPPER("copper", Items.COPPER_CHESTPLATE, Items.COPPER_INGOT, "Copper Ingot", "Armored Copper Elytra"),
    CHAINMAIL("chainmail", Items.CHAINMAIL_CHESTPLATE, Items.IRON_INGOT, "Iron Ingot", "Armored Chainmail Elytra"),
    IRON("iron", Items.IRON_CHESTPLATE, Items.IRON_INGOT, "Iron Ingot", "Armored Iron Elytra"),
    GOLD("gold", Items.GOLDEN_CHESTPLATE, Items.GOLD_INGOT, "Gold Ingot", "Armored Golden Elytra"),
    DIAMOND("diamond", Items.DIAMOND_CHESTPLATE, Items.DIAMOND, "Diamond", "Armored Diamond Elytra"),
    NETHERITE("netherite", Items.NETHERITE_CHESTPLATE, Items.NETHERITE_INGOT, "Netherite Ingot", "Armored Netherite Elytra");

    private final String id;
    private final Item chestplate;
    private final Item repairMaterial;
    private final String repairLabel;
    private final String displayName;
    private final ResourceKey<EquipmentAsset> equipmentAsset;
    private final Identifier itemModel;

    ArmoredElytraTier(String id, Item chestplate, Item repairMaterial, String repairLabel, String displayName) {
        this.id = id;
        this.chestplate = chestplate;
        this.repairMaterial = repairMaterial;
        this.repairLabel = repairLabel;
        this.displayName = displayName;
        this.equipmentAsset = ResourceKey.create(
                EquipmentAssets.ROOT_ID,
                Identifier.fromNamespaceAndPath(ArmoredElytraMod.MOD_ID, id + "_elytra")
        );
        this.itemModel = Identifier.fromNamespaceAndPath(ArmoredElytraMod.MOD_ID, id + "_armored_elytra");
    }

    public String id() {
        return id;
    }

    public Item chestplate() {
        return chestplate;
    }

    public Item repairMaterial() {
        return repairMaterial;
    }

    public String repairLabel() {
        return repairLabel;
    }

    public String displayName() {
        return displayName;
    }

    public ResourceKey<EquipmentAsset> equipmentAsset() {
        return equipmentAsset;
    }

    public Identifier itemModel() {
        return itemModel;
    }

    public static ArmoredElytraTier fromChestplate(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Item item = stack.getItem();
        for (ArmoredElytraTier tier : values()) {
            if (tier.chestplate == item) {
                return tier;
            }
        }
        return null;
    }
}
