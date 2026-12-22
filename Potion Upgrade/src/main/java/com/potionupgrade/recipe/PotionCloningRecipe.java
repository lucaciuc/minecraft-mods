package com.potionupgrade.recipe;

import com.mojang.serialization.MapCodec;
import com.potionupgrade.PotionUpgrades;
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
 * Shapeless crafting recipe for cloning any effect-bearing potion (Normal, Splash, Lingering,
 * upgraded Level X / 30-min, custom-named) or Ominous Bottle:
 * <pre>
 *   1x Source Potion + 1x Blank Vessel (Glass Bottle / Water / Awkward / Mundane / Thick Potion) + 1x Amethyst Shard
 *     -> 1x Exact Clone (and the original Source Potion remains in the crafting grid)
 * </pre>
 * Returning 1 copy per craft while keeping the source in the grid respects potions' max stack size of 1
 * and allows rapid batch cloning via shift-click with stacked Glass Bottles and Amethyst Shards.
 */
public class PotionCloningRecipe extends CustomRecipe {
    public static final PotionCloningRecipe INSTANCE = new PotionCloningRecipe();
    public static final MapCodec<PotionCloningRecipe> MAP_CODEC = MapCodec.unit(INSTANCE);
    public static final StreamCodec<RegistryFriendlyByteBuf, PotionCloningRecipe> STREAM_CODEC = StreamCodec.unit(INSTANCE);
    public static final RecipeSerializer<PotionCloningRecipe> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

    public PotionCloningRecipe() {
        super();
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !findSourceIfValid(input).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        ItemStack source = findSourceIfValid(input);
        return source.isEmpty() ? ItemStack.EMPTY : source.copyWithCount(1);
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (PotionUpgrades.isClonablePotion(stack)) {
                remaining.set(i, stack.copyWithCount(1));
                break;
            }
        }
        return remaining;
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return SERIALIZER;
    }

    private static ItemStack findSourceIfValid(CraftingInput input) {
        if (input.ingredientCount() != 3) {
            return ItemStack.EMPTY;
        }

        ItemStack source = ItemStack.EMPTY;
        boolean hasVessel = false;
        boolean hasCatalyst = false;

        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) continue;

            if (PotionUpgrades.isClonablePotion(stack)) {
                if (!source.isEmpty()) return ItemStack.EMPTY;
                source = stack;
            } else if (PotionUpgrades.isBlankVessel(stack)) {
                if (hasVessel) return ItemStack.EMPTY;
                hasVessel = true;
            } else if (stack.is(Items.AMETHYST_SHARD)) {
                if (hasCatalyst) return ItemStack.EMPTY;
                hasCatalyst = true;
            } else {
                return ItemStack.EMPTY;
            }
        }

        return (!source.isEmpty() && hasVessel && hasCatalyst) ? source : ItemStack.EMPTY;
    }
}
