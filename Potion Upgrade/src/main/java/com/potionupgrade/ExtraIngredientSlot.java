package com.potionupgrade;

import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipePropertySet;

/**
 * Second top ingredient slot for the Brewing Stand, accepting all vanilla brewing reagents
 * plus the mod's Luck ingredient (Emerald). Placed outside the mixin package so Mixin never
 * blocks classloading it at runtime.
 */
public final class ExtraIngredientSlot extends Slot {
    private final RecipePropertySet reagents;

    public ExtraIngredientSlot(RecipePropertySet reagents, Container container, int slot, int x, int y) {
        super(container, slot, x, y, Slot.Section.INPUT);
        this.reagents = reagents;
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        return this.reagents.test(stack) || PotionUpgrades.isCustomReagent(stack);
    }

    @Override
    public Component getNarrationName() {
        return Component.translatable("narration.slot.name.ingredient");
    }
}
