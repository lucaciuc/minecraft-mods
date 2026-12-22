package com.lucaciuc.enchantupgrade.mixin;

import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.inventory.EnchantmentMenu$3")
public abstract class EnchantmentMenuLapisSlotMixin {
    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$allowCatalystsInLapisSlot(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (EnchantUpgradeHelper.isCatalyst(stack)) {
            cir.setReturnValue(true);
        }
    }
}
