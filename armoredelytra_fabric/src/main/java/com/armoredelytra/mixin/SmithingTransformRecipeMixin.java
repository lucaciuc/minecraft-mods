package com.armoredelytra.mixin;

import com.armoredelytra.ArmoredElytraHelper;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Ensures Smithing Table upgrades (e.g., Armored Diamond Elytra -> Armored Netherite Elytra)
 * automatically upgrade the 3D armored wings, item sprite, combined max durability, and repair material.
 */
@Mixin(SmithingTransformRecipe.class)
public abstract class SmithingTransformRecipeMixin {
    @ModifyReturnValue(
            method = "assemble(Lnet/minecraft/world/item/crafting/SmithingRecipeInput;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN")
    )
    private ItemStack armoredelytra$upgradeTierOnSmithing(ItemStack original, SmithingRecipeInput input) {
        ArmoredElytraHelper.upgradeAfterSmithing(original);
        return original;
    }
}
