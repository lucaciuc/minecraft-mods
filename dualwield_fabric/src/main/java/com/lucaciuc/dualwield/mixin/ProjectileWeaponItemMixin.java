package com.lucaciuc.dualwield.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ProjectileWeaponItem.class)
public abstract class ProjectileWeaponItemMixin {
    @ModifyReturnValue(method = "createProjectile", at = @At("RETURN"))
    private Projectile dualwield$prepare(Projectile projectile, Level level, LivingEntity shooter, ItemStack weapon, ItemStack ammo, boolean isCrit) {
        DualRanged.prepareProjectile(projectile, shooter);
        return projectile;
    }
}
