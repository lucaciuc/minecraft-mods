package com.lucaciuc.enchantupgrade.mixin.compat.easyanvils;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import fuzs.easyanvils.common.world.inventory.state.BuiltInAnvilMenu;
import fuzs.easyanvils.common.world.inventory.state.VanillaAnvilMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VanillaAnvilMenu.class)
public abstract class VanillaAnvilMenuCompatMixin extends BuiltInAnvilMenu {
    protected VanillaAnvilMenuCompatMixin(Inventory inventory, ContainerLevelAccess access) {
        super(inventory, access);
    }

    @WrapOperation(
            method = "createAnvilResult",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/enchantment/Enchantment;getMaxLevel()I"
            )
    )
    private int enchantupgrade$preserveOverlevelInEasyAnvilsComparison(Enchantment enchantment, Operation<Integer> original) {
        int vanillaMax = original.call(enchantment);
        return EnchantUpgradeHelper.getPreservedMaxLevel(
                this.inputSlots.getItem(0),
                this.inputSlots.getItem(1),
                enchantment,
                vanillaMax
        );
    }
}
