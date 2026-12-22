package com.potionupgrade.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.PotionIngredient;
import net.minecraft.world.item.crafting.RecipeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets Ominous Bottles be placed, shift-clicked, and hoppered into a Brewing Stand's bottle slots. */
@Mixin(PotionIngredient.class)
public abstract class PotionIngredientMixin {

    @ModifyReturnValue(method = "isPotionInput", at = @At("RETURN"))
    private static boolean potionupgrade$acceptOminousBottle(boolean original, ItemStack stack, RecipeAccess recipeAccess) {
        return original || stack.is(Items.OMINOUS_BOTTLE);
    }
}
