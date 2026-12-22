package com.bowlooting.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Makes Quick Charge I–III speed up Bow draw charge time (+25% faster per level). */
@Mixin(BowItem.class)
public abstract class BowQuickChargeMixin {
    @WrapOperation(
            method = "releaseUsing",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/BowItem;getPowerForTime(I)F"
            )
    )
    private float bowlooting$applyQuickChargeToBow(
            int useTime,
            Operation<Float> original,
            @Local(argsOnly = true) ItemStack bow,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) LivingEntity shooter
    ) {
        var qcOpt = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.QUICK_CHARGE);
        if (qcOpt.isPresent()) {
            int qcLevel = EnchantmentHelper.getItemEnchantmentLevel(qcOpt.get(), bow);
            if (qcLevel > 0) {
                // Quick Charge I/II/III -> 1.25x / 1.50x / 1.75x charge speed (full power in 16 / 14 / 12 ticks).
                int scaledTicks = Math.round(useTime * (1.0f + qcLevel * 0.25f));
                return original.call(scaledTicks);
            }
        }
        return original.call(useTime);
    }
}
