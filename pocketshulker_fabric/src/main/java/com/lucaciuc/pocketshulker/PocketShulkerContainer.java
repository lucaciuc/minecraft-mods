package com.lucaciuc.pocketshulker;

import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public final class PocketShulkerContainer extends SimpleContainer {
    private final ServerPlayer owner;
    private final int inventorySlot;
    private final ItemStack expectedShulker;

    public PocketShulkerContainer(ServerPlayer owner, int inventorySlot, ItemStack shulkerStack) {
        super(PocketShulkerHelper.SHULKER_SLOTS);
        this.owner = owner;
        this.inventorySlot = inventorySlot;
        this.expectedShulker = shulkerStack;

        NonNullList<ItemStack> loaded = PocketShulkerHelper.readContents(shulkerStack);
        for (int i = 0; i < PocketShulkerHelper.SHULKER_SLOTS; i++) {
            super.setItem(i, loaded.get(i));
        }
    }

    private boolean isShulkerIntact() {
        if (!this.owner.isAlive() || this.owner.hasDisconnected()) {
            return false;
        }
        ItemStack current = this.owner.getInventory().getItem(this.inventorySlot);
        return current == this.expectedShulker && PocketShulkerHelper.isShulkerBox(current) && current.getCount() == 1;
    }

    private void saveToShulker() {
        if (!isShulkerIntact()) {
            return;
        }
        NonNullList<ItemStack> items = NonNullList.withSize(PocketShulkerHelper.SHULKER_SLOTS, ItemStack.EMPTY);
        for (int i = 0; i < PocketShulkerHelper.SHULKER_SLOTS; i++) {
            items.set(i, this.getItem(i));
        }
        PocketShulkerHelper.writeContents(this.expectedShulker, items);
    }

    @Override
    public void setChanged() {
        super.setChanged();
        saveToShulker();
    }

    @Override
    public boolean stillValid(Player player) {
        return player == this.owner && isShulkerIntact();
    }

    @Override
    public void startOpen(ContainerUser user) {
        this.owner.level().playSound(null, this.owner.blockPosition(), SoundEvents.SHULKER_BOX_OPEN, SoundSource.PLAYERS, 0.5f, 1.0f);
    }

    @Override
    public void stopOpen(ContainerUser user) {
        saveToShulker();
        this.owner.level().playSound(null, this.owner.blockPosition(), SoundEvents.SHULKER_BOX_CLOSE, SoundSource.PLAYERS, 0.5f, 1.0f);
    }
}
