package com.oresglow.client.mixin;

import com.oresglow.client.OresglowAmbientTracker;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Priority 1200 guarantees Fullbright's LightmapMixin (priority 1000) always runs first and
 * short-circuits cleanly when Fullbright is ON — zero conflict and zero wasted GPU passes.
 */
@Mixin(value = LightmapRenderStateExtractor.class, priority = 1200)
public abstract class AmbientLightmapMixin {
    @Shadow
    private boolean needsUpdate;

    @Inject(method = "extract", at = @At("HEAD"))
    private void oresglow$enableSmoothAmbientFrame(LightmapRenderState state, float partialTick, CallbackInfo ci) {
        if (OresglowAmbientTracker.isActive()) {
            this.needsUpdate = true;
        }
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void oresglow$applyAmbientWave(LightmapRenderState state, float partialTick, CallbackInfo ci) {
        OresglowAmbientTracker.applyToLightmap(state);
    }
}
