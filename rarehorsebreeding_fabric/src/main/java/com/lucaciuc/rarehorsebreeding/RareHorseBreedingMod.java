package com.lucaciuc.rarehorsebreeding;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.item.v1.DefaultItemComponentEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantable;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorMaterials;

import java.util.Map;

public final class RareHorseBreedingMod implements ModInitializer {
    /** The enchanting table only takes items with this value. Horse Armor gets the one of player armor of its material. */
    private static final Map<Item, ArmorMaterial> HORSE_ARMOR = Map.of(
            Items.LEATHER_HORSE_ARMOR, ArmorMaterials.LEATHER,
            Items.COPPER_HORSE_ARMOR, ArmorMaterials.COPPER,
            Items.IRON_HORSE_ARMOR, ArmorMaterials.IRON,
            Items.GOLDEN_HORSE_ARMOR, ArmorMaterials.GOLD,
            Items.DIAMOND_HORSE_ARMOR, ArmorMaterials.DIAMOND,
            Items.NETHERITE_HORSE_ARMOR, ArmorMaterials.NETHERITE
    );

    @Override
    public void onInitialize() {
        DefaultItemComponentEvents.MODIFY.register(context -> HORSE_ARMOR.forEach((armor, material) ->
                context.modify(armor, builder -> builder.set(DataComponents.ENCHANTABLE, new Enchantable(material.enchantmentValue())))));
    }
}
