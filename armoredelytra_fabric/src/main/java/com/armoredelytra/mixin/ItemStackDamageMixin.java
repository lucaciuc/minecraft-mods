package com.armoredelytra.mixin;

import com.armoredelytra.ArmoredElytraHelper;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Protects combined Armored Elytra from permanently vanishing at 0 durability: like vanilla Elytra,
 * it stops safely at 1 durability remaining (disabling flight and showing the broken-wing icon)
 * until repaired with Mending, its armor ingot/gem, or Phantom Membrane.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackDamageMixin {
    @ModifyVariable(method = "applyDamage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int armoredelytra$clampAtBrokenDurability(int newDamage) {
        ItemStack self = (ItemStack) (Object) this;
        if (ArmoredElytraHelper.isArmoredElytra(self)) {
            int maxDamage = self.getMaxDamage();
            if (maxDamage > 1 && newDamage >= maxDamage) {
                return maxDamage - 1;
            }
        }
        return newDamage;
    }
}
