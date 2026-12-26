package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.conditional.IsUsingItem;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Draws the off hand weapon as being used too. */
@Mixin(IsUsingItem.class)
public abstract class IsUsingItemMixin {
    @ModifyReturnValue(method = "get", at = @At("RETURN"))
    private boolean dualwield$offHandToo(
            boolean original, ItemStack stack, ClientLevel level, LivingEntity owner, int seed, ItemDisplayContext context
    ) {
        return original || owner != null && owner.getOffhandItem() == stack && DualRanged.isUsingBoth(owner);
    }
}
