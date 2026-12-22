package com.bowlooting.mixin;

import com.bowlooting.BowLootingHelper;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceWithEnchantedBonusCondition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Applies Looting from the fired Bow to rare mob drop chances (skulls, ingots, etc.). */
@Mixin(LootItemRandomChanceWithEnchantedBonusCondition.class)
public abstract class LootItemRandomChanceWithEnchantedBonusConditionMixin {

    @WrapOperation(
            method = "test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I"
            )
    )
    private int bowlooting$includeFiredBowLooting(
            Holder<Enchantment> enchantment,
            LivingEntity attacker,
            Operation<Integer> original,
            @Local(argsOnly = true) LootContext context
    ) {
        int handLevel = original.call(enchantment, attacker);
        int bowLevel = BowLootingHelper.getFiredBowLevel(enchantment, context);
        return Math.max(handLevel, bowLevel);
    }
}
