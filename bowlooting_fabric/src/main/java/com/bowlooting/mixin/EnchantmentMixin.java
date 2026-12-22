package com.bowlooting.mixin;

import com.bowlooting.BowLootingHelper;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Allows Looting on Bows &amp; Crossbows, Power/Punch/Flame/Infinity on Crossbows,
 * and Piercing/Multishot/Quick Charge on Bows while keeping vanilla exclusivities intact.
 */
@Mixin(Enchantment.class)
public abstract class EnchantmentMixin {

    @ModifyReturnValue(method = "isSupportedItem", at = @At("RETURN"))
    private boolean bowlooting$allowWeaponEnchantsSupported(boolean original, ItemStack stack) {
        return original || BowLootingHelper.isAllowedOnWeapon((Enchantment) (Object) this, stack);
    }

    @ModifyReturnValue(method = "canEnchant", at = @At("RETURN"))
    private boolean bowlooting$allowWeaponEnchantsCanEnchant(boolean original, ItemStack stack) {
        return original || BowLootingHelper.isAllowedOnWeapon((Enchantment) (Object) this, stack);
    }
}
