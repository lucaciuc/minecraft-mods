package com.potionupgrade.recipe;

import com.mojang.serialization.MapCodec;
import com.potionupgrade.PotionUpgrades;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Shapeless 1-item crafting recipe (works in both the 2x2 inventory grid and Crafting Table):
 * <ul>
 *   <li>1x Splash Potion -> 1x Normal Drinkable Potion</li>
 *   <li>1x Lingering Potion -> 1x Splash Potion (craft once more -> Normal Potion)</li>
 * </ul>
 * Preserves all effects, upgraded levels (up to X), extended durations (up to 30:00), Luck,
 * custom colors, and Anvil names.
 */
public class PotionRevertRecipe extends CustomRecipe {
    public static final PotionRevertRecipe INSTANCE = new PotionRevertRecipe();
    public static final MapCodec<PotionRevertRecipe> MAP_CODEC = MapCodec.unit(INSTANCE);
    public static final StreamCodec<RegistryFriendlyByteBuf, PotionRevertRecipe> STREAM_CODEC = StreamCodec.unit(INSTANCE);
    public static final RecipeSerializer<PotionRevertRecipe> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

    public PotionRevertRecipe() {
        super();
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !findRevertable(input).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        ItemStack source = findRevertable(input);
        if (source.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (source.is(Items.SPLASH_POTION)) {
            return PotionUpgrades.convertForm(source, Items.POTION);
        }
        if (source.is(Items.LINGERING_POTION)) {
            return PotionUpgrades.convertForm(source, Items.SPLASH_POTION);
        }
        return ItemStack.EMPTY;
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return SERIALIZER;
    }

    private static ItemStack findRevertable(CraftingInput input) {
        if (input.ingredientCount() != 1) {
            return ItemStack.EMPTY;
        }
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (!stack.isEmpty()) {
                return (stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION))
                        ? stack
                        : ItemStack.EMPTY;
            }
        }
        return ItemStack.EMPTY;
    }
}
