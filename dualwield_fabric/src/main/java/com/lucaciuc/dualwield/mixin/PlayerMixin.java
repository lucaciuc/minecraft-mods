package com.lucaciuc.dualwield.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualMelee;
import com.lucaciuc.dualwield.DualRanged;
import com.lucaciuc.dualwield.DualTools;
import com.lucaciuc.dualwield.PairState;
import com.lucaciuc.dualwield.PairUser;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerMixin implements PairUser {
    @Unique
    private final PairState dualwield$state = new PairState();

    @Override
    public PairState dualwield$state() {
        return this.dualwield$state;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void dualwield$countOffHandCooldown(CallbackInfo ci) {
        this.dualwield$state.tick(((Player) (Object) this).getOffhandItem());
    }

    @Inject(method = "getProjectile", at = @At("HEAD"), cancellable = true)
    private void dualwield$rocketsFromInventory(ItemStack weapon, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack ammo = DualRanged.findAmmo((Player) (Object) this, weapon);
        if (ammo != null) {
            cir.setReturnValue(ammo);
        }
    }

    @Inject(method = "attack", at = @At("HEAD"))
    private void dualwield$beforeAttack(Entity target, CallbackInfo ci) {
        DualMelee.beforeHit((Player) (Object) this, target);
    }

    @Inject(method = "stabAttack", at = @At("HEAD"))
    private void dualwield$beforeStab(
            EquipmentSlot slot, Entity target, float damage, boolean dealsDamage, boolean dealsKnockback, boolean dismounts,
            CallbackInfoReturnable<Boolean> cir
    ) {
        Player player = (Player) (Object) this;
        // Charging with a spear hits on every tick of contact and has its own limit.
        if (!player.isUsingItem()) {
            DualMelee.beforeHit(player, target);
        }
    }

    @ModifyReturnValue(method = "getDestroySpeed", at = @At("RETURN"))
    private float dualwield$mineWithBoth(float speed, BlockState block) {
        return DualTools.mineWithBoth((Player) (Object) this, block, speed);
    }
}
