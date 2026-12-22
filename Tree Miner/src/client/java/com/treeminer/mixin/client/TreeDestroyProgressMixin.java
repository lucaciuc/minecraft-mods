package com.treeminer.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Objects;

/**
 * Prevents the client mining progress bar from resetting mid-swing when a streamed
 * felling job updates the axe's durability component.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class TreeDestroyProgressMixin {
    @WrapOperation(
            method = "sameDestroyTarget",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;isSameItemSameComponents(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"
            )
    )
    private boolean treeminer$ignoreDamageChangeDuringStream(
            ItemStack mainHand,
            ItemStack destroyingItem,
            Operation<Boolean> original
    ) {
        if (original.call(mainHand, destroyingItem)) {
            return true;
        }
        if (mainHand.isEmpty() || destroyingItem.isEmpty()) {
            return false;
        }
        if (!mainHand.is(destroyingItem.getItem()) || !mainHand.isDamageableItem()) {
            return false;
        }
        return Objects.equals(mainHand.get(DataComponents.ENCHANTMENTS), destroyingItem.get(DataComponents.ENCHANTMENTS))
                && Objects.equals(mainHand.get(DataComponents.CUSTOM_NAME), destroyingItem.get(DataComponents.CUSTOM_NAME))
                && Objects.equals(mainHand.get(DataComponents.TOOL), destroyingItem.get(DataComponents.TOOL));
    }
}
