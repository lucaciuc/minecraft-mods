package com.craftabletrident.mixin;

import com.craftabletrident.TridentLootingHelper;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Allows Looting on Tridents in Enchanting Table, Anvil, Enchanting Infuser, and /enchant. */
@Mixin(Enchantment.class)
public abstract class EnchantmentMixin {

    @ModifyReturnValue(method = "isSupportedItem", at = @At("RETURN"))
    private boolean craftabletrident$allowLootingSupported(boolean original, ItemStack stack) {
        return original || (stack.is(Items.TRIDENT) && TridentLootingHelper.isLooting((Enchantment) (Object) this));
    }

    @ModifyReturnValue(method = "canEnchant", at = @At("RETURN"))
    private boolean craftabletrident$allowLootingCanEnchant(boolean original, ItemStack stack) {
        return original || (stack.is(Items.TRIDENT) && TridentLootingHelper.isLooting((Enchantment) (Object) this));
    }
}
