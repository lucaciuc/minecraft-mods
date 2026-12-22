package com.lucaciuc.enchantupgrade.mixin;

import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(EnchantmentMenu.class)
public abstract class EnchantmentMenuMixin extends AbstractContainerMenu implements UpgradeSelectionAccess {
    @Shadow
    @Final
    private Container enchantSlots;

    @Shadow
    @Final
    private ContainerLevelAccess access;

    @Shadow
    @Final
    public int[] costs;

    @Shadow
    public abstract void slotsChanged(Container container);

    @Unique
    private boolean euUpgradeMode = false;
    @Unique
    private int euPage = 0;
    @Unique
    private int euUpgradeableCount = 0;
    @Unique
    private int euCatalystType = EnchantUpgradeHelper.CATALYST_NONE;

    protected EnchantmentMenuMixin(MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("TAIL"))
    private void enchantupgrade$registerEtableDataSlots(int containerId, Inventory inventory, ContainerLevelAccess access, CallbackInfo ci) {
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return euUpgradeMode ? 1 : 0;
            }

            @Override
            public void set(int value) {
                euUpgradeMode = value != 0;
            }
        });
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return euPage;
            }

            @Override
            public void set(int value) {
                euPage = value;
            }
        });
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return euUpgradeableCount;
            }

            @Override
            public void set(int value) {
                euUpgradeableCount = value;
            }
        });
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return euCatalystType;
            }

            @Override
            public void set(int value) {
                euCatalystType = value;
            }
        });
    }

    @Inject(method = "slotsChanged", at = @At("TAIL"))
    private void enchantupgrade$updateEtableUpgradeState(Container container, CallbackInfo ci) {
        this.enchantupgrade$refreshUpgradeState();
    }

    @Override
    public void enchantupgrade$refreshUpgradeState() {
        ItemStack target = this.slots.size() > 0 ? this.slots.get(0).getItem() : ItemStack.EMPTY;
        ItemStack catalyst = this.slots.size() > 1 ? this.slots.get(1).getItem() : ItemStack.EMPTY;

        int catType = EnchantUpgradeHelper.getCatalystType(catalyst);
        List<EnchantmentInstance> list = (target.getCount() == 1 && catType != EnchantUpgradeHelper.CATALYST_NONE)
                ? EnchantUpgradeHelper.getUpgradeableEnchantments(target)
                : List.of();

        if (!list.isEmpty()) {
            this.euUpgradeMode = true;
            this.euUpgradeableCount = list.size();
            this.euCatalystType = catType;
            int totalPages = (list.size() + 2) / 3;
            if (this.euPage < 0 || this.euPage >= totalPages) {
                this.euPage = 0;
            }
            // Ensure vanilla random-enchant rows stay suppressed while in Upgrade Mode.
            for (int i = 0; i < this.costs.length; i++) {
                this.costs[i] = 0;
            }
        } else {
            this.euUpgradeMode = false;
            this.euPage = 0;
            this.euUpgradeableCount = 0;
            this.euCatalystType = EnchantUpgradeHelper.CATALYST_NONE;
        }
    }

    @Inject(method = "clickMenuButton", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$handleEtableUpgradeButtons(Player player, int id, CallbackInfoReturnable<Boolean> cir) {
        if (id < EnchantUpgradeHelper.BUTTON_PREV || id > EnchantUpgradeHelper.BUTTON_ETABLE_ROW_2) {
            return;
        }
        this.enchantupgrade$refreshUpgradeState();
        if (!this.euUpgradeMode) {
            cir.setReturnValue(false);
            return;
        }

        int totalPages = Math.max(1, (this.euUpgradeableCount + 2) / 3);
        if (id == EnchantUpgradeHelper.BUTTON_PREV) {
            if (totalPages > 1) {
                this.euPage = Math.floorMod(this.euPage - 1, totalPages);
                this.broadcastChanges();
            }
            cir.setReturnValue(true);
            return;
        }
        if (id == EnchantUpgradeHelper.BUTTON_NEXT) {
            if (totalPages > 1) {
                this.euPage = Math.floorMod(this.euPage + 1, totalPages);
                this.broadcastChanges();
            }
            cir.setReturnValue(true);
            return;
        }

        int row = id - EnchantUpgradeHelper.BUTTON_ETABLE_ROW_0;
        if (row < 0 || row > 2) {
            cir.setReturnValue(false);
            return;
        }

        Slot targetSlot = this.slots.get(0);
        Slot catalystSlot = this.slots.get(1);
        ItemStack target = targetSlot.getItem();
        ItemStack catalyst = catalystSlot.getItem();

        List<EnchantmentInstance> list = EnchantUpgradeHelper.getUpgradeableEnchantments(target);
        int idx = this.euPage * 3 + row;
        if (target.getCount() != 1 || idx < 0 || idx >= list.size()) {
            cir.setReturnValue(false);
            return;
        }

        int catType = EnchantUpgradeHelper.getCatalystType(catalyst);
        int cost = EnchantUpgradeHelper.getCatalystCostForType(catType);
        if (cost <= 0 || (!player.hasInfiniteMaterials() && catalyst.getCount() < cost)) {
            cir.setReturnValue(false);
            return;
        }

        EnchantmentInstance chosen = list.get(idx);
        ItemStack upgraded = EnchantUpgradeHelper.applyPush(target, chosen.enchantment(), chosen.level() + 1);
        targetSlot.set(upgraded);

        if (!player.hasInfiniteMaterials()) {
            catalyst.shrink(cost);
            if (catalyst.isEmpty()) {
                catalystSlot.set(ItemStack.EMPTY);
            } else {
                catalystSlot.setChanged();
            }
        }
        targetSlot.setChanged();

        this.access.execute((level, pos) -> level.playSound(
                null,
                pos,
                SoundEvents.ENCHANTMENT_TABLE_USE,
                SoundSource.BLOCKS,
                1.0F,
                level.getRandom().nextFloat() * 0.1F + 0.9F
        ));
        this.enchantupgrade$refreshUpgradeState();
        this.broadcastChanges();
        cir.setReturnValue(true);
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$quickMoveToEtable(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        if (index < 2 || index >= this.slots.size()) {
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
            this.slotsChanged(this.enchantSlots);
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
            this.slotsChanged(this.enchantSlots);
            cir.setReturnValue(copy);
        }
    }

    @Override
    public boolean enchantupgrade$isUpgradeMode() {
        return this.euUpgradeMode;
    }

    @Override
    public int enchantupgrade$getSelectedIndex() {
        return this.euPage;
    }

    @Override
    public int enchantupgrade$getUpgradeableCount() {
        return this.euUpgradeableCount;
    }

    @Override
    public int enchantupgrade$getCatalystType() {
        return this.euCatalystType;
    }

    @Override
    public ItemStack enchantupgrade$getTargetStack() {
        return this.slots.size() > 0 ? this.slots.get(0).getItem() : ItemStack.EMPTY;
    }

    @Override
    public ItemStack enchantupgrade$getCatalystStack() {
        return this.slots.size() > 1 ? this.slots.get(1).getItem() : ItemStack.EMPTY;
    }
}
