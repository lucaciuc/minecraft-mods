package com.lucaciuc.enchantupgrade.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CrossbowItem.class)
public abstract class CrossbowItemMixin {
    /**
     * Prevents Quick Charge V-X from pushing crossbow charge duration to <= 0 ticks
     * (which breaks vanilla crossbow loading). Smoothly clamps to a 2-tick minimum.
     */
    @ModifyReturnValue(method = "getChargeDuration", at = @At("RETURN"))
    private static int enchantupgrade$clampQuickChargeDuration(int rawDuration, ItemStack stack, LivingEntity entity) {
        if (rawDuration <= 5) {
            // Vanilla Quick Charge III = 10 ticks, IV = 5 ticks, V = 0, VI = -5, ..., X = -25.
            // Map <= 5 smoothly to 5 -> 4 -> 3 -> 2 (never < 2 so reload sounds and state stay valid).
            if (rawDuration <= -15) {
                return 2;
            }
            if (rawDuration <= -5) {
                return 3;
            }
            if (rawDuration <= 0) {
                return 4;
            }
        }
        return Math.max(2, rawDuration);
    }
}
