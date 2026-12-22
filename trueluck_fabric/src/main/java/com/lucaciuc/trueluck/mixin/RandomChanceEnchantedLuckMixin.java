package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceWithEnchantedBonusCondition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Scales the final probability computed by {@link LootItemRandomChanceWithEnchantedBonusCondition}
 * after enchantment-level lookup so positive Luck stacks cleanly with Bow/Crossbow/Rocket Looting
 * mods (such as Bow Looting) instead of bypassing them.
 */
@Mixin(LootItemRandomChanceWithEnchantedBonusCondition.class)
public abstract class RandomChanceEnchantedLuckMixin {
    @ModifyVariable(
            method = "test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z",
            at = @At("STORE"),
            ordinal = 0
    )
    private float trueluck$scaleFinalEnchantedChance(float baseChance, LootContext context) {
        float luck = context.getLuck();
        return luck > 0.0f ? TrueLuckHelper.adjustRandomChance(baseChance, luck) : baseChance;
    }
}
