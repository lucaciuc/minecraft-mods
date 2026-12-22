package com.lucaciuc.enchantupgrade.mixin.compat.infuser.client;

import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import fuzs.enchantinginfuser.common.client.gui.screens.inventory.InfuserScreen;
import fuzs.enchantinginfuser.common.world.inventory.InfuserMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InfuserScreen.class)
public abstract class InfuserScreenCompatMixin {
    @Shadow
    private void refreshButton(int dataSlot) {
        throw new AssertionError();
    }

    @Unique
    private int euLastAffordableSteps = -1;

    @Inject(method = "refreshSearchResults", at = @At("TAIL"))
    private void enchantupgrade$refreshEnchantButtonOnLevelChange(CallbackInfo ci) {
        this.refreshButton(1);
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void enchantupgrade$refreshOnInventoryCatalystChange(GuiGraphicsExtractor extractor, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        int affordable = EnchantUpgradeHelper.getAffordableSteps(mc.player);
        if (affordable != this.euLastAffordableSteps) {
            this.euLastAffordableSteps = affordable;
            this.refreshButton(1);
        }
    }
}
