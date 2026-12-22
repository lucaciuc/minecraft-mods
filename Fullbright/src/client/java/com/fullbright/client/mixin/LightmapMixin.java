package com.fullbright.client.mixin;

import com.fullbright.FullbrightState;
import com.fullbright.client.compat.IrisCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Single unified True Fullbright extractor hook:
 * <ul>
 *   <li>When Fullbright + {@code clearDarknessEffects} are enabled (and no Iris shader pack is active),
 *       synthesizes a pure-white {@link LightmapRenderState} directly (zero {@code EnvironmentAttributeProbe}
 *       queries, safe even when {@code player == null}, and prevents Iris's {@code MixinLightTexture} from
 *       caching a stale {@code darknessLightFactor}).</li>
 *   <li>Once {@link LightmapRenderMixin} confirms the GPU lightmap texture is cleared solid white,
 *       short-circuits both {@code tick()} and {@code extract()}: 0 RNG calls, 0 CPU attribute probes,
 *       0 Vulkan UBO maps, and 0 GPU RenderPasses/sec.</li>
 *   <li>When {@code clearDarknessEffects} is OFF (or Iris shaders are active), runs vanilla extraction
 *       normally and sets {@code ambientColor = WHITE} at {@code RETURN}.</li>
 * </ul>
 */
@Mixin(LightmapRenderStateExtractor.class)
abstract class LightmapMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private boolean needsUpdate;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void fullbright$skipTickWhenStatic(CallbackInfo ci) {
        if (FullbrightState.gpuTextureIsWhite
                && FullbrightState.enabled
                && FullbrightState.clearDarknessEffects
                && !FullbrightState.dirty
                && !IrisCompat.isShaderPackInUse()) {
            ci.cancel();
        }
    }

    @Inject(method = "extract", at = @At("HEAD"), cancellable = true)
    private void fullbright$beforeExtract(LightmapRenderState state, float partialTick, CallbackInfo ci) {
        boolean irisShaders = IrisCompat.isShaderPackInUse();

        if (FullbrightState.enabled && FullbrightState.clearDarknessEffects && !irisShaders) {
            if (FullbrightState.gpuTextureIsWhite && !FullbrightState.dirty) {
                state.needsUpdate = false;
                this.needsUpdate = false;
                ci.cancel();
                return;
            }

            // Synthesize pure-white state directly; LightmapRenderMixin will fast-clear the GPU texture once.
            FullbrightState.dirty = false;
            FullbrightState.gpuTextureIsWhite = false;
            FullbrightState.stateIsWhite = true;

            state.needsUpdate = true;
            state.ambientColor = LightmapRenderStateExtractor.WHITE;
            state.brightness = 1.0F;
            state.darknessEffectScale = 0.0F;
            state.bossOverlayWorldDarkening = 0.0F;
            state.nightVisionEffectIntensity = 0.0F;
            state.skyFactor = 0.0F;
            state.blockFactor = 0.0F;
            this.needsUpdate = false;

            IrisCompat.clearDarknessLightFactor();
            ci.cancel();
            return;
        }

        FullbrightState.stateIsWhite = false;

        if (FullbrightState.dirty) {
            // Only consume dirty once vanilla extract() can actually run (level & player present).
            if (this.minecraft.level != null && this.minecraft.player != null) {
                FullbrightState.dirty = false;
            }
            FullbrightState.gpuTextureIsWhite = false;
            this.needsUpdate = true;
        }
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void fullbright$apply(LightmapRenderState state, float partialTick, CallbackInfo ci) {
        if (!state.needsUpdate || this.needsUpdate || !FullbrightState.enabled) {
            return;
        }

        state.ambientColor = LightmapRenderStateExtractor.WHITE;

        if (FullbrightState.clearDarknessEffects) {
            state.brightness = 1.0F;
            state.darknessEffectScale = 0.0F;
            state.bossOverlayWorldDarkening = 0.0F;
            IrisCompat.clearDarknessLightFactor();
        }
    }
}
