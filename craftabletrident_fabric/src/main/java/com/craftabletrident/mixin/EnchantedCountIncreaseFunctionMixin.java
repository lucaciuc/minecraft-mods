package com.craftabletrident.mixin;

import com.craftabletrident.TridentLootingHelper;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.EnchantedCountIncreaseFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Applies Looting from a thrown Trident to mob drop count bonuses even when the player's hand is empty mid-flight. */
@Mixin(EnchantedCountIncreaseFunction.class)
public abstract class EnchantedCountIncreaseFunctionMixin {

    @WrapOperation(
            method = "run",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I"
            )
    )
    private int craftabletrident$includeThrownTridentLooting(
            Holder<Enchantment> enchantment,
            LivingEntity attacker,
            Operation<Integer> original,
            @Local(argsOnly = true) LootContext context
    ) {
        int handLevel = original.call(enchantment, attacker);
        int tridentLevel = TridentLootingHelper.getThrownTridentLevel(enchantment, context);
        return Math.max(handLevel, tridentLevel);
    }
}
