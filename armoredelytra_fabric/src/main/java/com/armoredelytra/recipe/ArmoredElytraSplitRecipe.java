package com.armoredelytra.recipe;

import com.armoredelytra.ArmoredElytraHelper;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Shapeless crafting recipe: 1x Armored Elytra + 1x Shears -> outputs the standalone Elytra
 * while keeping the restored Chestplate and Shears in the crafting grid (zero lost items, zero duping).
 */
public final class ArmoredElytraSplitRecipe extends CustomRecipe {
    public static final ArmoredElytraSplitRecipe INSTANCE = new ArmoredElytraSplitRecipe();
    public static final MapCodec<ArmoredElytraSplitRecipe> MAP_CODEC = MapCodec.unit(INSTANCE);
    public static final StreamCodec<RegistryFriendlyByteBuf, ArmoredElytraSplitRecipe> STREAM_CODEC = StreamCodec.unit(INSTANCE);
    public static final RecipeSerializer<ArmoredElytraSplitRecipe> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

    private ArmoredElytraSplitRecipe() {
        super();
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !findArmoredIfValid(input).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        ItemStack armored = findArmoredIfValid(input);
        if (armored.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return ArmoredElytraHelper.split(armored).elytra();
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (ArmoredElytraHelper.isArmoredElytra(stack)) {
                remaining.set(i, ArmoredElytraHelper.split(stack).chestplate());
            } else if (stack.is(Items.SHEARS)) {
                ItemStack shears = stack.copyWithCount(1);
                if (shears.isDamageableItem()) {
                    int nextDmg = shears.getDamageValue() + 1;
                    if (nextDmg < shears.getMaxDamage()) {
                        shears.setDamageValue(nextDmg);
                        remaining.set(i, shears);
                    }
                } else {
                    remaining.set(i, shears);
                }
            }
        }
        return remaining;
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return SERIALIZER;
    }

    private static ItemStack findArmoredIfValid(CraftingInput input) {
        if (input.ingredientCount() != 2) {
            return ItemStack.EMPTY;
        }
        ItemStack armored = ItemStack.EMPTY;
        boolean hasShears = false;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) continue;
            if (ArmoredElytraHelper.isArmoredElytra(stack)) {
                if (!armored.isEmpty()) return ItemStack.EMPTY;
                armored = stack;
            } else if (stack.is(Items.SHEARS)) {
                if (hasShears) return ItemStack.EMPTY;
                hasShears = true;
            } else {
                return ItemStack.EMPTY;
            }
        }
        return (!armored.isEmpty() && hasShears) ? armored : ItemStack.EMPTY;
    }
}
