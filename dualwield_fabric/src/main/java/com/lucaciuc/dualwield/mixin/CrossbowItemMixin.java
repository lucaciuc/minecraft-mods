package com.lucaciuc.dualwield.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CrossbowItem.class)
public abstract class CrossbowItemMixin {
    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void dualwield$use(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (DualRanged.isPair(player)) {
            cir.setReturnValue(DualRanged.use(player, hand));
        }
    }

    /** Covers rockets, which a crossbow makes on its own. */
    @ModifyReturnValue(method = "createProjectile", at = @At("RETURN"))
    private Projectile dualwield$prepare(Projectile projectile, Level level, LivingEntity shooter, ItemStack weapon, ItemStack ammo, boolean isCrit) {
        DualRanged.prepareProjectile(projectile, shooter);
        return projectile;
    }
}
