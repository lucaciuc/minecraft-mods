package com.lucaciuc.enchantupgrade.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(SmithingMenu.class)
public abstract class SmithingMenuMixin extends ItemCombinerMenu implements UpgradeSelectionAccess {
    @Shadow
    @Final
    private DataSlot hasRecipeError;

    @Unique
    private boolean euUpgradeMode = false;
    @Unique
    private int euSelectedIndex = 0;
    @Unique
    private int euUpgradeableCount = 0;
    @Unique
    private int euCatalystType = EnchantUpgradeHelper.CATALYST_NONE;
    @Unique
    private int euCatalystCost = 0;

    protected SmithingMenuMixin(
            MenuType<?> menuType,
            int containerId,
            Inventory inventory,
            ContainerLevelAccess access,
            ItemCombinerMenuSlotDefinition slotDefinition
    ) {
        super(menuType, containerId, inventory, access, slotDefinition);
    }

    @WrapOperation(
            method = "createInputSlotDefinitions",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/inventory/ItemCombinerMenuSlotDefinition$Builder;withSlot(IIILjava/util/function/Predicate;)Lnet/minecraft/world/inventory/ItemCombinerMenuSlotDefinition$Builder;"
            )
    )
    private static ItemCombinerMenuSlotDefinition.Builder enchantupgrade$allowEnchantedItemsAndCatalysts(
            ItemCombinerMenuSlotDefinition.Builder builder,
            int slotIndex,
            int x,
            int y,
            Predicate<ItemStack> mayPlace,
            Operation<ItemCombinerMenuSlotDefinition.Builder> original
    ) {
        Predicate<ItemStack> wrapped = mayPlace;
        if (slotIndex == SmithingMenu.BASE_SLOT) {
            wrapped = stack -> mayPlace.test(stack) || EnchantUpgradeHelper.hasUpgradeableEnchantments(stack);
        } else if (slotIndex == SmithingMenu.ADDITIONAL_SLOT) {
            wrapped = stack -> mayPlace.test(stack) || EnchantUpgradeHelper.isCatalyst(stack);
        }
        return original.call(builder, slotIndex, x, y, wrapped);
    }

    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;Lnet/minecraft/world/level/Level;)V", at = @At("TAIL"))
    private void enchantupgrade$registerSmithingDataSlots(
            int containerId,
            Inventory inventory,
            ContainerLevelAccess access,
            Level level,
            CallbackInfo ci
    ) {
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
                return euSelectedIndex;
            }

            @Override
            public void set(int value) {
                euSelectedIndex = value;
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

    @Inject(method = "canMoveIntoInputSlots", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$allowQuickMoveUpgradeItems(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (EnchantUpgradeHelper.hasUpgradeableEnchantments(stack) && !this.getSlot(SmithingMenu.BASE_SLOT).hasItem()) {
            cir.setReturnValue(true);
            return;
        }
        if (EnchantUpgradeHelper.isCatalyst(stack)) {
            ItemStack cur = this.getSlot(SmithingMenu.ADDITIONAL_SLOT).getItem();
            if (cur.isEmpty() || (ItemStack.isSameItemSameComponents(cur, stack) && cur.getCount() < cur.getMaxStackSize())) {
                cir.setReturnValue(true);
            }
        }
    }

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$computeSmithingUpgrade(CallbackInfo ci) {
        ItemStack template = this.inputSlots.getItem(SmithingMenu.TEMPLATE_SLOT);
        ItemStack base = this.inputSlots.getItem(SmithingMenu.BASE_SLOT);
        ItemStack addition = this.inputSlots.getItem(SmithingMenu.ADDITIONAL_SLOT);

        if (template.isEmpty()) {
            EnchantUpgradeHelper.UpgradePlan plan = EnchantUpgradeHelper.planUpgrade(base, addition, this.euSelectedIndex);
            if (plan != null) {
                this.euUpgradeMode = true;
                this.euSelectedIndex = plan.selectedIndex();
                this.euUpgradeableCount = plan.upgradeable().size();
                this.euCatalystType = plan.catalystType();
                this.euCatalystCost = plan.catalystCost();
                this.resultSlots.setRecipeUsed(null);
                this.resultSlots.setItem(0, plan.upgradedStack());
                this.hasRecipeError.set(0);
                this.broadcastChanges();
                ci.cancel();
                return;
            }
        }

        this.euUpgradeMode = false;
        this.euSelectedIndex = 0;
        this.euUpgradeableCount = 0;
        this.euCatalystType = EnchantUpgradeHelper.CATALYST_NONE;
        this.euCatalystCost = 0;
    }

    @Inject(method = "onTake", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$consumeSmithingCatalyst(Player player, ItemStack stack, CallbackInfo ci) {
        if (!this.euUpgradeMode) {
            return;
        }
        stack.onCraftedBy(player, stack.getCount());
        this.inputSlots.setItem(SmithingMenu.BASE_SLOT, ItemStack.EMPTY);
        ItemStack addition = this.inputSlots.getItem(SmithingMenu.ADDITIONAL_SLOT);
        int consume = Math.max(1, this.euCatalystCost);
        if (!addition.isEmpty()) {
            if (addition.getCount() > consume) {
                addition.shrink(consume);
                this.inputSlots.setItem(SmithingMenu.ADDITIONAL_SLOT, addition);
            } else {
                this.inputSlots.setItem(SmithingMenu.ADDITIONAL_SLOT, ItemStack.EMPTY);
            }
        }
        this.access.execute((lvl, pos) -> lvl.levelEvent(1044, pos, 0));
        this.createResult();
        ci.cancel();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (this.euUpgradeMode && this.euUpgradeableCount > 1) {
            if (id == EnchantUpgradeHelper.BUTTON_PREV) {
                this.euSelectedIndex = Math.floorMod(this.euSelectedIndex - 1, this.euUpgradeableCount);
                this.createResult();
                this.broadcastChanges();
                return true;
            }
            if (id == EnchantUpgradeHelper.BUTTON_NEXT) {
                this.euSelectedIndex = Math.floorMod(this.euSelectedIndex + 1, this.euUpgradeableCount);
                this.createResult();
                this.broadcastChanges();
                return true;
            }
        }
        return super.clickMenuButton(player, id);
    }

    @Override
    public boolean enchantupgrade$isUpgradeMode() {
        return this.euUpgradeMode;
    }

    @Override
    public int enchantupgrade$getSelectedIndex() {
        return this.euSelectedIndex;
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
        return this.inputSlots.getItem(SmithingMenu.BASE_SLOT);
    }

    @Override
    public ItemStack enchantupgrade$getCatalystStack() {
        return this.inputSlots.getItem(SmithingMenu.ADDITIONAL_SLOT);
    }
}
