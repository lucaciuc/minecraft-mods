package com.fullbright.client.mixin;

import com.fullbright.FullbrightState;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.util.ARGB;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fast-clears the GPU lightmap texture to pure white {@code (1, 1, 1, 1)} in a single GPU command
 * when Fullbright's static white state is active (skipping UBO mapping, {@code lightmap.fsh} shader
 * execution, RenderPass creation, and ring-buffer rotation), and confirms {@link FullbrightState#gpuTextureIsWhite}
 * ONLY after the GPU command actually executes (preventing desync if Dynamic FPS skips rendering).
 */
@Mixin(Lightmap.class)
abstract class LightmapRenderMixin {

    @Unique
    private static final Vector4fc FULLBRIGHT_WHITE = ARGB.vector4fFromARGB32(-1);

    @Shadow
    @Final
    private GpuTexture texture;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void fullbright$fastClearWhite(LightmapRenderState state, CallbackInfo ci) {
        if (state.needsUpdate
                && FullbrightState.stateIsWhite
                && FullbrightState.enabled
                && FullbrightState.clearDarknessEffects
                && !FullbrightState.dirty) {
            RenderSystem.getDevice().createCommandEncoder().clearColorTexture(this.texture, FULLBRIGHT_WHITE);
            FullbrightState.gpuTextureIsWhite = true;
            ci.cancel();
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void fullbright$clearWhiteFlagOnNormalRender(LightmapRenderState state, CallbackInfo ci) {
        if (state.needsUpdate) {
            FullbrightState.gpuTextureIsWhite = false;
        }
    }
}
