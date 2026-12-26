package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.UseDuration;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Each bow of a pair shows its own draw. */
@Mixin(UseDuration.class)
public abstract class UseDurationMixin {
    @ModifyReturnValue(method = "get", at = @At("RETURN"))
    private float dualwield$ownDraw(float original, ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
        if (stack.is(Items.BOW) && owner != null && owner.asLivingEntity() instanceof Player player && DualRanged.isFiring(player)) {
            boolean offHand = player.getOffhandItem() == stack;
            return (offHand ? DualRanged.clock(player).off : DualRanged.clock(player).main).progress(0.0F) * BowItem.MAX_DRAW_DURATION;
        }
        return original;
    }
}
