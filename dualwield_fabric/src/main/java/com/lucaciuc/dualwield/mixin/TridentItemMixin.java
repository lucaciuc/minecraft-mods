package com.lucaciuc.dualwield.mixin;

import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(TridentItem.class)
public abstract class TridentItemMixin {
    @ModifyArg(
            method = "releaseUsing",
            index = 0,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/projectile/Projectile;spawnProjectileFromRotation(Lnet/minecraft/world/entity/projectile/Projectile$ProjectileFactory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;FFF)Lnet/minecraft/world/entity/projectile/Projectile;"
            )
    )
    private Projectile.ProjectileFactory<?> dualwield$fromOwnSide(
            Projectile.ProjectileFactory<?> factory, ServerLevel level, ItemStack stack, LivingEntity thrower, float angle, float power, float uncertainty
    ) {
        return (l, shooter, thrown) -> {
            Projectile trident = factory.create(l, shooter, thrown);
            DualRanged.prepareProjectile(trident, shooter);
            return trident;
        };
    }
}
