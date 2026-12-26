package com.lucaciuc.rarehorsebreeding.mixin;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.equine.SkeletonHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SkeletonHorse.class)
public abstract class SkeletonHorseMixin extends AbstractHorse {
    protected SkeletonHorseMixin(EntityType<? extends AbstractHorse> type, Level level) {
        super(type, level);
    }

    @Shadow
    public abstract boolean isTrap();

    /**
     * The game never lets a Skeleton Horse eat, and ignores the player completely while it is not tame. This follows
     * the steps of a Zombie Horse, so it can be fed, and tamed by riding. One that is still a trap stays untouched.
     */
    @Inject(method = "mobInteract", at = @At("HEAD"), cancellable = true)
    private void rarehorsebreeding$feedAndTame(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (this.isTrap()) {
            return;
        }
        ItemStack held = player.getItemInHand(hand);
        boolean opensInventory = !this.isBaby() && this.isTamed() && player.isSecondaryUseActive();
        if (!this.isVehicle() && !opensInventory && !held.isEmpty()) {
            if (this.isFood(held)) {
                cir.setReturnValue(this.fedFood(player, held));
                return;
            }
            if (!this.isTamed()) {
                this.makeMad();
                cir.setReturnValue(InteractionResult.SUCCESS);
                return;
            }
        }
        if (!this.isTamed()) {
            cir.setReturnValue(super.mobInteract(player, hand));
        }
    }
}
