package com.tradepredictor.client.mixin;

import com.tradepredictor.client.MerchantScreenHooks;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {

    @Inject(method = "init", at = @At("TAIL"))
    private void tradepredictor$afterInit(CallbackInfo ci) {
        if ((Object) this instanceof MerchantScreenHooks hooks) {
            hooks.tradepredictor$ensureOverlayButton();
        }
    }
}
