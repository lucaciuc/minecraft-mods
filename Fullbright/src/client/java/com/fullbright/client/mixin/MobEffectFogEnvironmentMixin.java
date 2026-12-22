package com.fullbright.client.mixin;

import com.fullbright.FullbrightState;
import net.minecraft.client.renderer.fog.environment.MobEffectFogEnvironment;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Suppresses Warden Darkness (15-block black fog wall) and Blindness (5-block fog wall) when
 * Fullbright and {@code clearDarknessEffects} are enabled. Water, lava, snow, and atmospheric fog
 * are unaffected.
 */
@Mixin(MobEffectFogEnvironment.class)
abstract class MobEffectFogEnvironmentMixin {

    @Inject(method = "isApplicable", at = @At("HEAD"), cancellable = true)
    private void fullbright$clearDarknessFog(FogType fogType, Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (FullbrightState.enabled && FullbrightState.clearDarknessEffects) {
            cir.setReturnValue(false);
        }
    }
}
