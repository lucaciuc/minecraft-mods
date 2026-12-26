package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.CrossbowPull;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Each crossbow of a pair shows its own reload. */
@Mixin(CrossbowPull.class)
public abstract class CrossbowPullMixin {
    @ModifyReturnValue(method = "get", at = @At("RETURN"))
    private float dualwield$ownReload(float original, ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
        if (owner != null && owner.asLivingEntity() instanceof Player player && DualRanged.isFiring(player)) {
            boolean offHand = player.getOffhandItem() == stack;
            return (offHand ? DualRanged.clock(player).off : DualRanged.clock(player).main).progress(0.0F);
        }
        return original;
    }
}
