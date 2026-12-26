package com.lucaciuc.dualwield.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BowItem.class)
public abstract class BowItemMixin {
    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void dualwield$use(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (DualRanged.isPair(player)) {
            cir.setReturnValue(DualRanged.use(player, hand));
        }
    }

    /** The bow wears out in the hand that holds it. */
    @ModifyExpressionValue(
            method = "releaseUsing",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getUsedItemHand()Lnet/minecraft/world/InteractionHand;")
    )
    private InteractionHand dualwield$shootingHand(InteractionHand hand, @Local(argsOnly = true) LivingEntity shooter) {
        InteractionHand shooting = shooter instanceof Player player ? DualRanged.clock(player).shooting : null;
        return shooting != null ? shooting : hand;
    }
}
