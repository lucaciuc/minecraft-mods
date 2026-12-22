package com.armoredelytra.recipe;

import com.armoredelytra.ArmoredElytraHelper;
import com.mojang.serialization.MapCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Shapeless crafting recipe: 1x Chestplate + 1x Elytra -> Armored Elytra (works in 2x2 inventory or Crafting Table).
 * Also supported in Anvils (including Easy Anvils) with optional renaming.
 */
public final class ArmoredElytraCombineRecipe extends CustomRecipe {
    public static final ArmoredElytraCombineRecipe INSTANCE = new ArmoredElytraCombineRecipe();
    public static final MapCodec<ArmoredElytraCombineRecipe> MAP_CODEC = MapCodec.unit(INSTANCE);
    public static final StreamCodec<RegistryFriendlyByteBuf, ArmoredElytraCombineRecipe> STREAM_CODEC = StreamCodec.unit(INSTANCE);
    public static final RecipeSerializer<ArmoredElytraCombineRecipe> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

    private ArmoredElytraCombineRecipe() {
        super();
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return findPair(input) != null;
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        ItemStack[] pair = findPair(input);
        if (pair == null) {
            return ItemStack.EMPTY;
        }
        return ArmoredElytraHelper.combine(pair[0], pair[1], null).result();
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return SERIALIZER;
    }

    private static ItemStack[] findPair(CraftingInput input) {
        if (input.ingredientCount() != 2) {
            return null;
        }
        ItemStack chestplate = ItemStack.EMPTY;
        ItemStack elytra = ItemStack.EMPTY;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) continue;
            if (ArmoredElytraHelper.isCombinableChestplate(stack)) {
                if (!chestplate.isEmpty()) return null;
                chestplate = stack;
            } else if (ArmoredElytraHelper.isPlainElytra(stack)) {
                if (!elytra.isEmpty()) return null;
                elytra = stack;
            } else {
                return null;
            }
        }
        return (!chestplate.isEmpty() && !elytra.isEmpty()) ? new ItemStack[]{chestplate, elytra} : null;
    }
}
