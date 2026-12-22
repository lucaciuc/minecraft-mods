package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(EnchantmentHelper.class)
public abstract class EnchantmentHelperLuckMixin {
    @ModifyReturnValue(method = "processEquipmentDropChance", at = @At("RETURN"))
    private static float trueluck$scaleEquipmentDropChance(
            float originalChance,
            ServerLevel level,
            LivingEntity entity,
            DamageSource damageSource,
            float baseChance
    ) {
        if (baseChance <= 0.0f) {
            return originalChance;
        }
        Player attacker = TrueLuckHelper.resolveAttackerPlayer(damageSource);
        if (attacker == null) {
            return originalChance;
        }
        float luck = attacker.getLuck();
        if (luck <= 0.0f) {
            return originalChance;
        }
        if (originalChance >= 1.0f) {
            return originalChance;
        }
        // +10% per positive Luck level (Luck X = +100%, guaranteed worn armor/crossbow drops).
        // Bad Luck is intentionally left vanilla.
        return Math.min(1.0f, originalChance + luck * 0.10f);
    }

    @ModifyVariable(method = "selectEnchantment", at = @At("HEAD"), argsOnly = true, index = 2)
    private static int trueluck$boostEnchantingPower(int originalLevel) {
        float luck = TrueLuckHelper.ENCHANTING_LUCK.get();
        if (luck <= 0.0f) {
            return originalLevel;
        }
        int delta = Math.clamp(Math.round(luck), 0, 15);
        return originalLevel + delta;
    }

    @ModifyReturnValue(method = "processMobExperience", at = @At("RETURN"))
    private static int trueluck$boostMobExperience(
            int originalXp,
            ServerLevel level,
            Entity killer,
            Entity victim,
            int baseXp
    ) {
        if (originalXp <= 0) {
            return originalXp;
        }
        Player player = null;
        if (killer instanceof Player p) {
            player = p;
        } else if (killer instanceof Projectile proj && proj.getOwner() instanceof Player owner) {
            player = owner;
        } else if (victim instanceof LivingEntity living) {
            player = living.getLastHurtByPlayer();
        }
        if (player == null) {
            return originalXp;
        }
        float luck = player.getLuck();
        if (luck <= 0.0f) {
            return originalXp;
        }
        float mult = 1.0f + Math.min(luck, 10.0f) * 0.10f; // Up to 2x XP at Luck X
        return Math.max(originalXp, Math.round(originalXp * mult));
    }
}
