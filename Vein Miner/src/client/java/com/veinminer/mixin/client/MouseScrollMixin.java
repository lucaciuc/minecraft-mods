package com.veinminer.mixin.client;

import com.veinminer.client.VeinMinerClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Captures mouse scroll wheel input when holding VeinMiner's activation key with a digging tool
 * so the player can spin the Shape Roulette Carousel or adjust live tunnel depth without shifting hotbar slots.
 */
@Mixin(MouseHandler.class)
public abstract class MouseScrollMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void veinminer$onMouseScroll(long window, double xOffset, double yOffset, CallbackInfo ci) {
        if (window == 0L || window != this.minecraft.getWindow().handle()) {
            return;
        }
        if (yOffset == 0.0) {
            return;
        }
        if (VeinMinerClient.handleInGameScroll(this.minecraft, yOffset)) {
            ci.cancel();
        }
    }
}
