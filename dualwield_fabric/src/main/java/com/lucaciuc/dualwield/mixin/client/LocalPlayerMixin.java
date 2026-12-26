package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualConfig;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @ModifyReturnValue(method = "itemUseSpeedMultiplier", at = @At("RETURN"))
    private float dualwield$walkWhileFiring(float original) {
        return DualRanged.isFiring((LocalPlayer) (Object) this) ? DualConfig.get().walkSpeedWhileFiring : original;
    }
}
