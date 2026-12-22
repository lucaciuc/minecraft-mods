package com.tradepredictor.client.mixin;

import com.tradepredictor.client.gui.TradePredictorHudRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class InGameHudMixin {

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void tradepredictor$renderHud(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        TradePredictorHudRenderer.renderHudOverlay(graphics);
    }
}
