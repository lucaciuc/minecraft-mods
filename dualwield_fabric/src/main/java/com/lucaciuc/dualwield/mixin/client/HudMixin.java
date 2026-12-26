package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lucaciuc.dualwield.DualMelee;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The attack indicator shows whichever weapon of a pair is closer to ready, since that one swings next. */
@Mixin(Hud.class)
public abstract class HudMixin {
    @ModifyExpressionValue(
            method = {"extractCrosshair", "extractItemHotbar"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getAttackStrengthScale(F)F")
    )
    private float dualwield$bestOfBoth(float strength) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && DualMelee.isPair(player) ? Math.max(strength, DualMelee.offHandStrength(player)) : strength;
    }
}
