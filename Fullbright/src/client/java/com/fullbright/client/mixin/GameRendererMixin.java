package com.fullbright.client.mixin;

import com.fullbright.FullbrightState;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Suppresses Wither boss fog color darkening ({@code FogRenderer.computeFogColor}) when Fullbright and
 * {@code clearDarknessEffects} are enabled, while letting {@code GameRenderer.tick()} keep tracking
 * the underlying value so toggling Fullbright OFF smoothly restores vanilla boss darkening.
 */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {

    @Inject(method = "bossOverlayWorldDarkening", at = @At("HEAD"), cancellable = true)
    private void fullbright$clearBossDarkening(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (FullbrightState.enabled && FullbrightState.clearDarknessEffects) {
            cir.setReturnValue(0.0F);
        }
    }
}
