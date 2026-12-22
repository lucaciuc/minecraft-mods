package com.lucaciuc.bulkoresmelter.mixin.client;

import com.lucaciuc.bulkoresmelter.client.FurnaceArrayPlacerClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Toggles Wall vs Floor mode with the mouse wheel while the interactive 3D Furnace Array Placer is active.
 */
@Mixin(MouseHandler.class)
public abstract class MouseScrollArrayMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void bulkoresmelter$onMouseScroll(long window, double xOffset, double yOffset, CallbackInfo ci) {
        if (window == 0L || window != this.minecraft.getWindow().handle()) {
            return;
        }
        if (FurnaceArrayPlacerClient.handleScroll(this.minecraft, yOffset)) {
            ci.cancel();
        }
    }
}
