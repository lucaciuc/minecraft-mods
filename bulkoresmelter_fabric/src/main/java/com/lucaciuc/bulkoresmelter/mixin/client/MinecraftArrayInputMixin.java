package com.lucaciuc.bulkoresmelter.mixin.client;

import com.lucaciuc.bulkoresmelter.client.FurnaceArrayPlacerClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Captures Right-Click (confirm placement even when aiming at open air) and Left-Click (clean cancel)
 * while Bulk Ore Smelter's interactive 3D Furnace Array Placer is active.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftArrayInputMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void bulkoresmelter$onRightClickConfirm(CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        if (FurnaceArrayPlacerClient.handleConfirmRightClick(self)) {
            ci.cancel();
        }
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void bulkoresmelter$onLeftClickCancel(CallbackInfoReturnable<Boolean> cir) {
        Minecraft self = (Minecraft) (Object) this;
        if (FurnaceArrayPlacerClient.handleCancelLeftClick(self)) {
            cir.setReturnValue(false);
        }
    }
}
