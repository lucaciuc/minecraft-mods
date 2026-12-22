package com.veinminer.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Objects;

/**
 * Prevents mining progress from resetting mid-swing when a tool's DAMAGE component changes
 * asynchronously (for example while a large streamed vein or tunnel batch finishes deducting durability).
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class VeinDestroyProgressMixin {
    @WrapOperation(
            method = "sameDestroyTarget",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;isSameItemSameComponents(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"
            )
    )
    private boolean veinminer$ignoreDamageChangeDuringBreak(ItemStack current, ItemStack destroying, Operation<Boolean> original) {
        if (original.call(current, destroying)) {
            return true;
        }
        if (current.isEmpty() || destroying.isEmpty() || !current.is(destroying.getItem()) || !current.isDamageableItem()) {
            return false;
        }
        return Objects.equals(current.get(DataComponents.ENCHANTMENTS), destroying.get(DataComponents.ENCHANTMENTS))
                && Objects.equals(current.get(DataComponents.CUSTOM_NAME), destroying.get(DataComponents.CUSTOM_NAME))
                && Objects.equals(current.get(DataComponents.TOOL), destroying.get(DataComponents.TOOL));
    }
}
