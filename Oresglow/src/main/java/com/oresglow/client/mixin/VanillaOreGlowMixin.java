package com.oresglow.client.mixin;

import com.mojang.blaze3d.vertex.QuadInstance;
import com.oresglow.OresglowCache;
import com.oresglow.OresglowState;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fallback mesh-time emissive lighting when running vanilla MC 26.4 without Sodium.
 */
@Mixin(ModelBlockRenderer.class)
public abstract class VanillaOreGlowMixin {
    @Shadow
    @Final
    private QuadInstance quadInstance;

    @Inject(method = "putQuadWithTint", at = @At("HEAD"), cancellable = true)
    private void oresglow$applyVanillaEmissive(
            BlockQuadOutput output,
            float x,
            float y,
            float z,
            BlockAndTintGetter level,
            BlockState state,
            BlockPos pos,
            BakedQuad quad,
            CallbackInfo ci
    ) {
        boolean isOverlay = quad.materialInfo().lightEmission() == 15 && OresglowCache.hasCustomOverlay(state);
        if (isOverlay) {
            if (!OresglowState.enabled || !OresglowState.rtxPixelMode || !OresglowCache.isGlowing(state)) {
                ci.cancel();
                return;
            }
            int targetLevel = OresglowState.glowLevel;
            int packed = (targetLevel >= 15) ? 0x00F000F0 : (targetLevel << 4);
            for (int i = 0; i < 4; i++) {
                this.quadInstance.setBrightness(i, (short) 255);
                this.quadInstance.setLightCoords(i, packed);
            }
            return;
        }

        if (!OresglowCache.isGlowing(state)) {
            return;
        }
        if (OresglowState.rtxPixelMode && OresglowCache.hasCustomOverlay(state)) {
            return;
        }

        int targetLevel = OresglowState.glowLevel;
        boolean liftCorners = OresglowState.cornerBoost;
        short minBrightness = (short) 224;

        for (int i = 0; i < 4; i++) {
            int current = this.quadInstance.getLightCoords(i);
            this.quadInstance.setLightCoords(i, OresglowCache.raiseBlockLight(current, targetLevel));
            if (liftCorners && (this.quadInstance.getBrightness(i) & 0xFF) < (minBrightness & 0xFF)) {
                this.quadInstance.setBrightness(i, minBrightness);
            }
        }
    }
}
