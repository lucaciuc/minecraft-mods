package com.lucaciuc.superbeacons.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = {
        "net.minecraft.world.inventory.BeaconMenu$1",
        "net.minecraft.world.inventory.BeaconMenu$PaymentSlot"
})
public abstract class BeaconPaymentStackMixin {
    @Inject(method = "getMaxStackSize", at = @At("HEAD"), cancellable = true)
    private void superbeacons$allowPaymentStacks(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(64);
    }
}
