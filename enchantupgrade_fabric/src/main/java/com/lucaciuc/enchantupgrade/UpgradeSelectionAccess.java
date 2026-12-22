package com.lucaciuc.enchantupgrade;

import net.minecraft.world.item.ItemStack;

public interface UpgradeSelectionAccess {
    boolean enchantupgrade$isUpgradeMode();

    int enchantupgrade$getSelectedIndex();

    int enchantupgrade$getUpgradeableCount();

    int enchantupgrade$getCatalystType();

    default boolean enchantupgrade$hasRepairConflict() {
        return false;
    }

    default boolean enchantupgrade$isRepairOverride() {
        return false;
    }

    ItemStack enchantupgrade$getTargetStack();

    default ItemStack enchantupgrade$getCatalystStack() {
        return ItemStack.EMPTY;
    }

    default void enchantupgrade$refreshUpgradeState() {}

    default void enchantupgrade$setAnvilNonUpgradeState(boolean hasRepairConflict) {}
}
