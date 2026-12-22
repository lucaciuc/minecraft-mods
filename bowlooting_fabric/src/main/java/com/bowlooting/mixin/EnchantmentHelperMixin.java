package com.bowlooting.mixin;

import com.bowlooting.BowLootingHelper;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Applies Looting from Bow/Crossbow arrows, crossbow fireworks, and redirected fireballs to equipment drop chances (+1% per level). */
@Mixin(EnchantmentHelper.class)
public abstract class EnchantmentHelperMixin {

    @ModifyReturnValue(method = "processEquipmentDropChance", at = @At("RETURN"))
    private static float bowlooting$includeFiredBowEquipmentDrop(
            float original,
            ServerLevel level,
            LivingEntity victim,
            DamageSource damageSource,
            float baseChance
    ) {
        if (damageSource.getEntity() instanceof Player player) {
            ItemStack weapon = BowLootingHelper.resolveProjectileWeapon(damageSource.getDirectEntity());
            if (!weapon.isEmpty()) {
                var lootingOpt = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.LOOTING);
                if (lootingOpt.isPresent()) {
                    var looting = lootingOpt.get();
                    int weaponLvl = EnchantmentHelper.getItemEnchantmentLevel(looting, weapon);
                    int handLvl = EnchantmentHelper.getEnchantmentLevel(looting, player);
                    if (weaponLvl > handLvl) {
                        return original + (weaponLvl - handLvl) * 0.01f;
                    }
                }
            }
        }
        return original;
    }
}
