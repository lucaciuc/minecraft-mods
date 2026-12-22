package com.fullbright.client.mixin;

import com.fullbright.FullbrightState;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents Warden Darkness and Blindness from hiding the sky, sun, moon, stars, and sunrise/sunset
 * in vanilla ({@code LevelRenderer.shouldRenderSky}) and Iris ({@code MixinLevelRenderer_Sky},
 * {@code MixinDimensionSpecialEffects}).
 * <p>
 * Guarded by {@code this.fogType == FogType.NONE} to preserve Sodium's underwater/lava/powder-snow
 * sky-culling optimization ({@code sodium/mixin/features/render/world/sky/LevelRendererMixin}).
 */
@Mixin(Camera.class)
abstract class CameraMixin {

    @Shadow
    private FogType fogType;

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void fullbright$restoreSkyUnderDarkness(CameraRenderState cameraState, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (FullbrightState.enabled && FullbrightState.clearDarknessEffects && this.fogType == FogType.NONE) {
            cameraState.entityRenderState.doesMobEffectBlockSky = false;
        }
    }
}
