package com.lucaciuc.enchantextractor.mixin;

import com.lucaciuc.enchantextractor.EnchantExtractorHelper;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = {
        "net.minecraft.world.inventory.GrindstoneMenu$2",
        "net.minecraft.world.inventory.GrindstoneMenu$3"
})
public abstract class GrindstoneInputSlotMixin {
    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
    private void enchantextractor$allowPlainBook(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (EnchantExtractorHelper.isPlainBook(stack)) {
            cir.setReturnValue(true);
        }
    }
}
