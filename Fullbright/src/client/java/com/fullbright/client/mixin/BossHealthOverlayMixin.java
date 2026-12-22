package com.fullbright.client.mixin;

import com.fullbright.FullbrightState;
import net.minecraft.client.gui.components.BossHealthOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Clears Wither / boss world fog across vanilla ({@code AtmosphericFogEnvironment}, {@code LevelRenderer}),
 * Iris ({@code MixinLevelRenderer_Sky}, {@code IrisExclusiveUniforms.isHeavyFog}), and Sodium Extra
 * ({@code FogDistanceHelper.isBossFogActive}) when Fullbright and {@code clearDarknessEffects} are enabled.
 */
@Mixin(BossHealthOverlay.class)
abstract class BossHealthOverlayMixin {

    @Inject(method = "shouldCreateWorldFog", at = @At("HEAD"), cancellable = true)
    private void fullbright$clearBossFog(CallbackInfoReturnable<Boolean> cir) {
        if (FullbrightState.enabled && FullbrightState.clearDarknessEffects) {
            cir.setReturnValue(false);
        }
    }
}
