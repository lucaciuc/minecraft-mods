package com.potionupgrade;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.BrewingInput;
import net.minecraft.world.item.crafting.BrewingRecipe;
import net.minecraft.world.item.crafting.PotionIngredient;
import net.minecraft.world.item.crafting.Recipe;

/**
 * A one-off brewing recipe that hands the brewing stand a result computed by {@link PotionUpgrades}. It is never
 * registered or loaded from data: the mixin creates it on the fly, so the stand's own logic (consuming the
 * ingredient, particles, sounds) runs unchanged.
 */
public final class UpgradeRecipe extends BrewingRecipe {
    public static final ResourceKey<Recipe<?>> KEY = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("potionupgrade", "upgrade"));

    private final ItemStack result;

    public UpgradeRecipe(ItemStack result) {
        // The constructor arguments are never used: matches() isn't called, and assemble() is overridden.
        super(PotionIngredient.of(Items.POTION), PotionIngredient.of(Items.GLOWSTONE_DUST), new ItemStackTemplate(Items.POTION));
        this.result = result;
    }

    @Override
    public ItemStack assemble(BrewingInput input) {
        return result.copy();
    }
}
