package com.bowlooting.mixin;

import com.bowlooting.SourceWeaponAccess;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Attaches the firing Crossbow stack to launched firework rockets so firework kills inherit Looting. */
@Mixin(CrossbowItem.class)
public abstract class CrossbowFireworkMixin {
    @ModifyReturnValue(method = "createProjectile", at = @At("RETURN"))
    private Projectile bowlooting$attachCrossbowToFirework(
            Projectile projectile,
            Level level,
            LivingEntity shooter,
            ItemStack weapon,
            ItemStack ammo,
            boolean isCrit
    ) {
        if (projectile instanceof FireworkRocketEntity
                && projectile instanceof SourceWeaponAccess access
                && weapon != null
                && !weapon.isEmpty()
                && weapon.is(Items.CROSSBOW)) {
            access.bowlooting$setSourceWeapon(weapon.copyWithCount(1));
        }
        return projectile;
    }
}
