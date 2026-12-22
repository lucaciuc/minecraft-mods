package com.bowlooting.mixin;

import com.bowlooting.BowLootingHelper;
import com.bowlooting.SourceWeaponAccess;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tracks Bow/Crossbow weapons across redirected projectiles (e.g. shooting a Ghast fireball with an arrow)
 * and Crossbow-fired fireworks so Looting persists even if the player swaps hotbar slots before impact.
 */
@Mixin(Projectile.class)
public abstract class ProjectileWeaponMixin implements SourceWeaponAccess {
    @Unique
    private ItemStack bowlooting$sourceWeapon = ItemStack.EMPTY;

    @Override
    public ItemStack bowlooting$getSourceWeapon() {
        return this.bowlooting$sourceWeapon;
    }

    @Override
    public void bowlooting$setSourceWeapon(ItemStack stack) {
        this.bowlooting$sourceWeapon = stack == null ? ItemStack.EMPTY : stack;
    }

    @Inject(method = "onRedirectProjectile", at = @At("TAIL"))
    private void bowlooting$propagateWeaponOnRedirect(Projectile target, CallbackInfo ci) {
        if (target instanceof SourceWeaponAccess targetAccess) {
            ItemStack weapon = BowLootingHelper.resolveProjectileWeapon((Projectile) (Object) this);
            if (!weapon.isEmpty()) {
                targetAccess.bowlooting$setSourceWeapon(weapon.copy());
            }
        }
    }
}
