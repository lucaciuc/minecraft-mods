package com.lucaciuc.pocketshulker;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

public final class PocketShulkerHelper {
    public static final int SHULKER_SLOTS = 27;

    private PocketShulkerHelper() {}

    public static boolean isShulkerBox(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    public static boolean isValidPlayerInventorySlot(int slot) {
        return (slot >= 0 && slot < 36) || slot == Inventory.SLOT_OFFHAND;
    }

    public static NonNullList<ItemStack> readContents(ItemStack shulker) {
        NonNullList<ItemStack> items = NonNullList.withSize(SHULKER_SLOTS, ItemStack.EMPTY);
        ItemContainerContents contents = shulker.get(DataComponents.CONTAINER);
        if (contents != null) {
            contents.copyInto(items);
        }
        return items;
    }

    public static void writeContents(ItemStack shulker, NonNullList<ItemStack> items) {
        boolean any = false;
        for (ItemStack item : items) {
            if (!item.isEmpty()) {
                any = true;
                break;
            }
        }
        if (!any) {
            shulker.remove(DataComponents.CONTAINER);
        } else {
            shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        }
    }

    public static boolean openShulkerFromSlot(ServerPlayer player, int inventorySlot) {
        if (!isValidPlayerInventorySlot(inventorySlot)) {
            return false;
        }
        ItemStack stack = player.getInventory().getItem(inventorySlot);
        if (!isShulkerBox(stack)) {
            return false;
        }
        // Prevent opening a stacked shulker (should never happen in vanilla, extra dupe guard).
        if (stack.getCount() != 1) {
            return false;
        }

        Component title = stack.getHoverName();
        PocketShulkerContainer container = new PocketShulkerContainer(player, inventorySlot, stack);
        player.openMenu(new SimpleMenuProvider(
                (syncId, inv, p) -> new PocketShulkerMenu(syncId, inv, container, inventorySlot),
                title
        ));
        return true;
    }
}
