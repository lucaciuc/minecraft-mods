package com.lucaciuc.enchantextractor.mixin;

import com.lucaciuc.enchantextractor.EnchantExtractorHelper;
import com.lucaciuc.enchantextractor.GrindstoneExtractorAccess;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GrindstoneMenu.class)
public abstract class GrindstoneMenuMixin extends AbstractContainerMenu implements GrindstoneExtractorAccess {
    @Shadow
    @Final
    private Container repairSlots;

    @Shadow
    protected abstract void createResult();

    @Unique
    private boolean eeExtractionMode = false;
    @Unique
    private int eeSelectedIndex = 0;
    @Unique
    private int eeRemovableCount = 0;
    @Unique
    private int eeXpCost = 0;

    protected GrindstoneMenuMixin(MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("TAIL"))
    private void enchantextractor$registerDataSlots(int containerId, Inventory inventory, ContainerLevelAccess access, CallbackInfo ci) {
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return eeExtractionMode ? 1 : 0;
            }

            @Override
            public void set(int value) {
                eeExtractionMode = value != 0;
            }
        });
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return eeSelectedIndex;
            }

            @Override
            public void set(int value) {
                eeSelectedIndex = value;
            }
        });
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return eeRemovableCount;
            }

            @Override
            public void set(int value) {
                eeRemovableCount = value;
            }
        });
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return eeXpCost;
            }

            @Override
            public void set(int value) {
                eeXpCost = value;
            }
        });
    }

    @Inject(method = "computeResult", at = @At("HEAD"), cancellable = true)
    private void enchantextractor$computeExtraction(ItemStack first, ItemStack second, CallbackInfoReturnable<ItemStack> cir) {
        EnchantExtractorHelper.ExtractionPlan plan = EnchantExtractorHelper.plan(this.repairSlots, this.eeSelectedIndex);
        if (plan != null) {
            this.eeExtractionMode = true;
            this.eeSelectedIndex = plan.selectedIndex();
            this.eeRemovableCount = plan.removable().size();
            this.eeXpCost = plan.xpCost();
            cir.setReturnValue(EnchantExtractorHelper.createExtractedBook(plan));
        } else {
            this.eeExtractionMode = false;
            this.eeSelectedIndex = 0;
            this.eeRemovableCount = 0;
            this.eeXpCost = 0;
        }
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (this.eeExtractionMode && this.eeRemovableCount > 1) {
            if (id == EnchantExtractorHelper.BUTTON_PREV) {
                this.eeSelectedIndex = Math.floorMod(this.eeSelectedIndex - 1, this.eeRemovableCount);
                this.createResult();
                this.broadcastChanges();
                return true;
            }
            if (id == EnchantExtractorHelper.BUTTON_NEXT) {
                this.eeSelectedIndex = Math.floorMod(this.eeSelectedIndex + 1, this.eeRemovableCount);
                this.createResult();
                this.broadcastChanges();
                return true;
            }
        }
        return super.clickMenuButton(player, id);
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void enchantextractor$quickMove(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        if (index == 2 && this.eeExtractionMode) {
            Slot resultSlot = this.slots.get(2);
            if (!resultSlot.hasItem() || !resultSlot.mayPickup(player)) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            ItemStack resultStack = resultSlot.getItem();
            ItemStack copy = resultStack.copy();
            if (!this.moveItemStackTo(resultStack, 3, 39, true)) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            resultSlot.onQuickCraft(resultStack, copy);
            resultSlot.onTake(player, copy);
            cir.setReturnValue(ItemStack.EMPTY);
            return;
        }

        if (index >= 3 && index < 39) {
            Slot slot = this.slots.get(index);
            if (slot != null && slot.hasItem() && EnchantExtractorHelper.isPlainBook(slot.getItem())) {
                ItemStack stack = slot.getItem();
                ItemStack copy = stack.copy();
                if (!this.moveItemStackTo(stack, 0, 2, false)) {
                    cir.setReturnValue(ItemStack.EMPTY);
                    return;
                }
                if (stack.isEmpty()) {
                    slot.setByPlayer(ItemStack.EMPTY);
                } else {
                    slot.setChanged();
                }
                cir.setReturnValue(copy);
            }
        }
    }

    @Override
    public boolean enchantextractor$isExtractionMode() {
        return this.eeExtractionMode;
    }

    @Override
    public int enchantextractor$getSelectedIndex() {
        return this.eeSelectedIndex;
    }

    @Override
    public int enchantextractor$getRemovableCount() {
        return this.eeRemovableCount;
    }

    @Override
    public int enchantextractor$getXpCost() {
        return this.eeXpCost;
    }

    @Override
    public Container enchantextractor$getRepairSlots() {
        return this.repairSlots;
    }

    @Override
    public void enchantextractor$refreshResult() {
        this.createResult();
        this.broadcastChanges();
    }
}
