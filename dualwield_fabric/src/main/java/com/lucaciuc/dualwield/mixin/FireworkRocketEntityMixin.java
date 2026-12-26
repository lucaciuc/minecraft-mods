package com.lucaciuc.dualwield.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.dualwield.DualConfig;
import com.lucaciuc.dualwield.DualRanged;
import com.lucaciuc.dualwield.HurtCooldown;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FireworkRocketEntity.class)
public abstract class FireworkRocketEntityMixin {
    @WrapOperation(
            method = "dealExplosionDamage",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z")
    )
    private boolean dualwield$everyRocketHurts(LivingEntity target, ServerLevel level, DamageSource source, float damage, Operation<Boolean> original) {
        if (DualConfig.get().everyArrowHurtsMobs && ((Entity) (Object) this).entityTags().contains(DualRanged.PAIR_TAG)) {
            HurtCooldown.clear(target);
        }
        return original.call(target, level, source, damage);
    }
}
