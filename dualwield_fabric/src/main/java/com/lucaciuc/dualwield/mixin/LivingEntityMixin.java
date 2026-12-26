package com.lucaciuc.dualwield.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.dualwield.DualRanged;
import com.lucaciuc.dualwield.PairUser;
import com.lucaciuc.dualwield.RangedClock;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @WrapOperation(
            method = "updateUsingItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;onUseTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;I)V")
    )
    private void dualwield$tickBoth(ItemStack stack, Level level, LivingEntity entity, int remainingTicks, Operation<Void> original) {
        if (entity instanceof Player player && DualRanged.isFiring(player)) {
            DualRanged.tick(level, player);
        } else {
            original.call(stack, level, entity, remainingTicks);
        }
    }

    @Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
    private void dualwield$releaseBoth(CallbackInfo ci) {
        if ((Object) this instanceof Player player && DualRanged.isFiring(player)) {
            DualRanged.release(player.level(), player);
            player.stopUsingItem();
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "releaseUsingItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;releaseUsing(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;I)V")
    )
    private void dualwield$throwBothTridents(ItemStack stack, Level level, LivingEntity entity, int remainingTicks, Operation<Void> original) {
        if (!(entity instanceof Player player) || player.getUsedItemHand() != InteractionHand.MAIN_HAND || !DualRanged.isTridentPair(player)) {
            original.call(stack, level, entity, remainingTicks);
            return;
        }
        RangedClock clock = DualRanged.clock(player);
        try {
            clock.shooting = InteractionHand.MAIN_HAND;
            original.call(stack, level, entity, remainingTicks);
            clock.shooting = InteractionHand.OFF_HAND;
            DualRanged.throwOffHandTrident(level, player, remainingTicks);
        } finally {
            clock.shooting = null;
        }
    }

    /** During an off hand attack the game believes it uses the main hand, so its animation has to be redirected. */
    @ModifyVariable(
            method = "swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z",
            at = @At("HEAD"),
            argsOnly = true
    )
    private InteractionHand dualwield$swingOffHand(InteractionHand hand) {
        return this.dualwield$isSwapped() ? InteractionHand.OFF_HAND : hand;
    }

    /** The same for the breaking effect of a weapon. */
    @ModifyArg(
            method = "onEquippedItemBroken",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;entityEventForEquipmentBreak(Lnet/minecraft/world/entity/EquipmentSlot;)B")
    )
    private EquipmentSlot dualwield$breakOffHand(EquipmentSlot slot) {
        return slot == EquipmentSlot.MAINHAND && this.dualwield$isSwapped() ? EquipmentSlot.OFFHAND : slot;
    }

    @Unique
    private boolean dualwield$isSwapped() {
        return (Object) this instanceof Player player && PairUser.state(player).isSwapped();
    }
}
