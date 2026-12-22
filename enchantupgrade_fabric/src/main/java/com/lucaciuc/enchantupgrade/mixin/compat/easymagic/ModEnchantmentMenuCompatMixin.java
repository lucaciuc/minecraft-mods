package com.lucaciuc.enchantupgrade.mixin.compat.easymagic;

import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import fuzs.easymagic.common.world.inventory.ModEnchantmentMenu;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ModEnchantmentMenu.class)
public abstract class ModEnchantmentMenuCompatMixin extends EnchantmentMenu {
    protected ModEnchantmentMenuCompatMixin(int containerId, Inventory inventory, ContainerLevelAccess access) {
        super(containerId, inventory, access);
    }

    @Inject(method = "slotsChanged", at = @At("TAIL"))
    private void enchantupgrade$refreshOnSlotsChanged(Container container, CallbackInfo ci) {
        if ((Object) this instanceof UpgradeSelectionAccess access) {
            access.enchantupgrade$refreshUpgradeState();
        }
    }

    @Inject(method = "slotChanged", at = @At("TAIL"))
    private void enchantupgrade$refreshOnSlotChanged(AbstractContainerMenu menu, int slotIndex, ItemStack stack, CallbackInfo ci) {
        if (menu == (Object) this && (slotIndex == 0 || slotIndex == 1) && (Object) this instanceof UpgradeSelectionAccess access) {
            access.enchantupgrade$refreshUpgradeState();
            this.broadcastChanges();
        }
    }

    @Inject(method = "clickMenuButton", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$delegateUpgradeButtons(Player player, int data, CallbackInfoReturnable<Boolean> cir) {
        if (data >= EnchantUpgradeHelper.BUTTON_PREV && data <= EnchantUpgradeHelper.BUTTON_ETABLE_ROW_2) {
            cir.setReturnValue(super.clickMenuButton(player, data));
        }
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$quickMoveUpgradeItems(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        // Easy Magic slots: 0 = item, 1 = lapis/catalyst, 2..37 = player inv, 38 = reroll catalyst.
        if (index < 2 || index >= 38) {
            return;
        }
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return;
        }
        ItemStack stack = slot.getItem();
        if (EnchantUpgradeHelper.isCatalyst(stack)) {
            ItemStack copy = stack.copy();
            if (!this.moveItemStackTo(stack, 1, 2, false)) {
                return;
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            if ((Object) this instanceof UpgradeSelectionAccess access) {
                access.enchantupgrade$refreshUpgradeState();
                this.broadcastChanges();
            }
            cir.setReturnValue(copy);
            return;
        }
        if (EnchantUpgradeHelper.hasUpgradeableEnchantments(stack) && !this.slots.get(0).hasItem()) {
            ItemStack copy = stack.copy();
            ItemStack single = stack.split(1);
            this.slots.get(0).setByPlayer(single);
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            if ((Object) this instanceof UpgradeSelectionAccess access) {
                access.enchantupgrade$refreshUpgradeState();
                this.broadcastChanges();
            }
            cir.setReturnValue(copy);
        }
    }
}
