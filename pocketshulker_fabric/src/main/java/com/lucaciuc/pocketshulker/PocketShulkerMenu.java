package com.lucaciuc.pocketshulker;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public final class PocketShulkerMenu extends ShulkerBoxMenu {
    private final int lockedInventorySlot;

    public PocketShulkerMenu(int containerId, Inventory playerInventory, Container shulkerContainer, int lockedInventorySlot) {
        super(containerId, playerInventory, shulkerContainer);
        this.lockedInventorySlot = lockedInventorySlot;
    }

    private boolean isLockedSlot(Slot slot, Player player) {
        return slot != null && slot.container == player.getInventory() && slot.getContainerSlot() == this.lockedInventorySlot;
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player player) {
        if (slotId >= 0 && slotId < this.slots.size()) {
            Slot slot = this.slots.get(slotId);
            if (isLockedSlot(slot, player)) {
                return;
            }
        }
        // Block hotbar / offhand swap targeting the opened Shulker Box slot.
        if (input == ContainerInput.SWAP) {
            if (button == this.lockedInventorySlot) {
                return;
            }
            if (button == 40 && this.lockedInventorySlot == Inventory.SLOT_OFFHAND) {
                return;
            }
        }
        super.clicked(slotId, button, input, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index >= 0 && index < this.slots.size() && isLockedSlot(this.slots.get(index), player)) {
            return ItemStack.EMPTY;
        }
        return super.quickMoveStack(player, index);
    }
}
