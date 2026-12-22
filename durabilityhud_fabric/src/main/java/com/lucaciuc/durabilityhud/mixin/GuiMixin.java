package com.lucaciuc.durabilityhud.mixin;

import com.lucaciuc.durabilityhud.DurabilityHudModClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class GuiMixin {

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void durabilityhud$onRender(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        DurabilityHudModClient.renderHud(graphics);
    }
}
