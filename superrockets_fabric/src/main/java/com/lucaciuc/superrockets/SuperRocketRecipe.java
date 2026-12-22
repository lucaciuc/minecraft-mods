package com.lucaciuc.superrockets;

import com.mojang.serialization.MapCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Shapeless Crafting Table recipe for stacking up to 256 Firework Stars onto a single Firework Rocket,
 * merging 2–9 rockets together, or boosting Flight Duration without losing stars.
 */
public final class SuperRocketRecipe extends CustomRecipe {
    public static final SuperRocketRecipe INSTANCE = new SuperRocketRecipe();
    public static final MapCodec<SuperRocketRecipe> MAP_CODEC = MapCodec.unit(INSTANCE);
    public static final StreamCodec<RegistryFriendlyByteBuf, SuperRocketRecipe> STREAM_CODEC = StreamCodec.unit(INSTANCE);
    public static final RecipeSerializer<SuperRocketRecipe> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

    private SuperRocketRecipe() {
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !SuperRocketHelper.tryAssembleCrafting(input).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        return SuperRocketHelper.tryAssembleCrafting(input);
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return SERIALIZER;
    }
}
