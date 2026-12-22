package com.craftabletrident.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Applies Looting from a thrown Trident to mob equipment drop chances (+1% per level, matching vanilla Looting). */
@Mixin(EnchantmentHelper.class)
public abstract class EnchantmentHelperMixin {

    @ModifyReturnValue(method = "processEquipmentDropChance", at = @At("RETURN"))
    private static float craftabletrident$includeThrownTridentEquipmentDrop(
            float original,
            ServerLevel level,
            LivingEntity victim,
            DamageSource damageSource,
            float baseChance
    ) {
        if (damageSource.getDirectEntity() instanceof ThrownTrident trident
                && damageSource.getEntity() instanceof Player player) {
            ItemStack weapon = trident.getWeaponItem();
            if (weapon != null && !weapon.isEmpty() && weapon.is(Items.TRIDENT)) {
                var lootingOpt = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.LOOTING);
                if (lootingOpt.isPresent()) {
                    var looting = lootingOpt.get();
                    int tridentLvl = EnchantmentHelper.getItemEnchantmentLevel(looting, weapon);
                    int handLvl = EnchantmentHelper.getEnchantmentLevel(looting, player);
                    if (tridentLvl > handLvl) {
                        return original + (tridentLvl - handLvl) * 0.01f;
                    }
                }
            }
        }
        return original;
    }
}
