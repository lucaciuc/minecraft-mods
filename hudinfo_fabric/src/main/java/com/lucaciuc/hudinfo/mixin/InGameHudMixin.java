package com.lucaciuc.hudinfo.mixin;

import com.lucaciuc.hudinfo.HudInfoModClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class InGameHudMixin {

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void hudinfo$onRender(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        HudInfoModClient.renderHud(graphics);
    }
}
