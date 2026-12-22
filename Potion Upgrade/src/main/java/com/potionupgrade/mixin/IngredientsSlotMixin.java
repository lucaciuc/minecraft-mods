package com.potionupgrade.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.potionupgrade.PotionUpgrades;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipePropertySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The brewing screen's ingredient slot, so the luck ingredient can be placed and shift-clicked in. */
@Mixin(targets = "net.minecraft.world.inventory.BrewingStandMenu$IngredientsSlot")
public abstract class IngredientsSlotMixin {

    @WrapOperation(
            method = "mayPlace",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/crafting/RecipePropertySet;test(Lnet/minecraft/world/item/ItemStack;)Z"
            )
    )
    private boolean potionupgrade$acceptLuckIngredient(RecipePropertySet reagents, ItemStack stack, Operation<Boolean> original) {
        return original.call(reagents, stack) || PotionUpgrades.isCustomReagent(stack);
    }
}
