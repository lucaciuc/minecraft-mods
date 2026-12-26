package com.lucaciuc.dualwield.mixin;

import com.lucaciuc.dualwield.DualConfig;
import com.lucaciuc.dualwield.DualRanged;
import com.lucaciuc.dualwield.HurtCooldown;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ThrownTrident.class)
public abstract class ThrownTridentMixin extends AbstractArrow {
    protected ThrownTridentMixin(EntityType<? extends AbstractArrow> type, Level level) {
        super(type, level);
    }

    /** Both tridents of a pair arrive at the same moment, and the second one would do nothing. */
    @Inject(method = "onHitEntity", at = @At("HEAD"))
    private void dualwield$bothHurt(EntityHitResult hit, CallbackInfo ci) {
        if (DualConfig.get().everyArrowHurtsMobs && this.entityTags().contains(DualRanged.PAIR_TAG)) {
            HurtCooldown.clear(hit.getEntity());
        }
    }

    /** Brings the second trident back to the off hand, so that the pair is ready to throw again. */
    @Inject(method = "tryPickup", at = @At("HEAD"), cancellable = true)
    private void dualwield$backToOffHand(Player player, CallbackInfoReturnable<Boolean> cir) {
        boolean canPickUp = this.pickup == Pickup.ALLOWED || this.isNoPhysics() && this.ownedBy(player);
        if (canPickUp && player.getOffhandItem().isEmpty() && this.entityTags().contains(DualRanged.OFF_HAND_TAG)) {
            player.setItemInHand(InteractionHand.OFF_HAND, this.getPickupItem());
            cir.setReturnValue(true);
        }
    }
}
