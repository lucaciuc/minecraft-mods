package com.oresglow.client.mixin;

import com.oresglow.OresglowCache;
import com.oresglow.OresglowState;
import net.caffeinemc.mods.sodium.client.model.light.LightMode;
import net.caffeinemc.mods.sodium.client.model.light.data.QuadLightData;
import net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext;
import net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl;
import net.caffeinemc.mods.sodium.client.render.model.SodiumShadeMode;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RTX-style animated pixel-emissive + classic full-block fallback for Sodium 0.9.4+mc26.4.
 * - Cancels the animated mineral overlay quad cleanly when Oresglow is OFF, in Full Cube mode, or the ore category is disabled.
 * - Keeps stone/deepslate/netherrack naturally shaded by cave light while the animated mineral veins gleam at full clarity.
 */
@Mixin(value = AbstractBlockRenderContext.class, remap = false)
public abstract class SodiumOreGlowMixin {
    @Shadow
    protected BlockState state;

    @Shadow
    @Final
    protected QuadLightData quadLightData;

    @Inject(method = "renderQuad", at = @At("HEAD"), cancellable = true)
    private void oresglow$filterOverlayQuad(MutableQuadViewImpl quad, CallbackInfo ci) {
        if (!quad.emissive()) {
            return;
        }
        if (OresglowCache.hasCustomOverlay(this.state)) {
            if (!OresglowState.enabled || !OresglowState.rtxPixelMode || !OresglowCache.isGlowing(this.state)) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "shadeQuad", at = @At("TAIL"))
    private void oresglow$applySodiumEmissive(
            MutableQuadViewImpl quad,
            LightMode lightMode,
            boolean emissive,
            SodiumShadeMode shadeMode,
            CallbackInfo ci
    ) {
        if (!OresglowCache.isGlowing(this.state)) {
            return;
        }

        // In RTX Pixel mode on blocks with our custom animated mineral overlay:
        // Leave the base stone/deepslate quad naturally lit by cave light;
        // lift ONLY the emissive mineral overlay to true unshaded 1.0f RTX luminosity so dark cave AO never dims the gems!
        if (OresglowState.rtxPixelMode && OresglowCache.hasCustomOverlay(this.state)) {
            if (emissive) {
                float[] br = this.quadLightData.br;
                int targetLevel = OresglowState.glowLevel;
                int packed = (targetLevel >= 15) ? 0x00F000F0 : (targetLevel << 4);
                for (int i = 0; i < 4; i++) {
                    br[i] = 1.0f;
                    quad.setLight(i, packed);
                }
            }
            return;
        }

        // Full Cube mode (or modded ores without a custom overlay model): illuminate full block cleanly
        int targetLevel = OresglowState.glowLevel;
        boolean liftCorners = OresglowState.cornerBoost;
        float[] br = this.quadLightData.br;

        for (int i = 0; i < 4; i++) {
            int current = quad.sodium$getLight(i);
            quad.setLight(i, OresglowCache.raiseBlockLight(current, targetLevel));
            if (liftCorners && br[i] < 0.88f) {
                br[i] = 0.88f;
            }
        }
    }
}
