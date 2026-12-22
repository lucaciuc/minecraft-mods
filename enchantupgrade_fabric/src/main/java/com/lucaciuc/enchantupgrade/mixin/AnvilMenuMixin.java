package com.lucaciuc.enchantupgrade.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMixin extends ItemCombinerMenu implements UpgradeSelectionAccess {
    @Shadow
    private int repairItemCountCost;

    @Shadow
    private boolean onlyRenaming;

    @Shadow
    @Final
    private DataSlot cost;

    @Unique
    private boolean euUpgradeMode = false;
    @Unique
    private int euSelectedIndex = 0;
    @Unique
    private int euUpgradeableCount = 0;
    @Unique
    private int euCatalystType = EnchantUpgradeHelper.CATALYST_NONE;
    @Unique
    private boolean euHasRepairConflict = false;
    @Unique
    private boolean euRepairOverride = false;

    protected AnvilMenuMixin(
            MenuType<?> menuType,
            int containerId,
            Inventory inventory,
            ContainerLevelAccess access,
            ItemCombinerMenuSlotDefinition slotDefinition
    ) {
        super(menuType, containerId, inventory, access, slotDefinition);
    }

    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("TAIL"))
    private void enchantupgrade$registerAnvilDataSlots(int containerId, Inventory inventory, ContainerLevelAccess access, CallbackInfo ci) {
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
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return (euHasRepairConflict ? 1 : 0) | (euRepairOverride ? 2 : 0);
            }

            @Override
            public void set(int value) {
                euHasRepairConflict = (value & 1) != 0;
                euRepairOverride = (value & 2) != 0;
            }
        });
    }

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$computeAnvilUpgrade(CallbackInfo ci) {
        if (this.enchantupgrade$tryApplyAnvilUpgrade()) {
            ci.cancel();
        }
    }

    @Unique
    protected boolean enchantupgrade$tryApplyAnvilUpgrade() {
        ItemStack left = this.inputSlots.getItem(0);
        ItemStack right = this.inputSlots.getItem(1);

        boolean conflict = EnchantUpgradeHelper.isAnvilRepairConflict(left, right);
        EnchantUpgradeHelper.UpgradePlan plan = EnchantUpgradeHelper.planUpgrade(left, right, this.euSelectedIndex);

        if (plan == null) {
            this.euUpgradeMode = false;
            this.euSelectedIndex = 0;
            this.euUpgradeableCount = 0;
            this.euCatalystType = EnchantUpgradeHelper.CATALYST_NONE;
            this.euHasRepairConflict = false;
            this.euRepairOverride = false;
            return false;
        }

        this.euHasRepairConflict = conflict;
        if (conflict && this.euRepairOverride) {
            this.euUpgradeMode = false;
            this.euUpgradeableCount = plan.upgradeable().size();
            this.euCatalystType = plan.catalystType();
            return false;
        }

        this.euUpgradeMode = true;
        this.euSelectedIndex = plan.selectedIndex();
        this.euUpgradeableCount = plan.upgradeable().size();
        this.euCatalystType = plan.catalystType();
        this.onlyRenaming = false;
        this.repairItemCountCost = plan.catalystCost();
        this.cost.set(0);
        this.resultSlots.setItem(0, plan.upgradedStack());
        this.broadcastChanges();
        return true;
    }

    /**
     * Preserves existing Level VI-X enchantments during normal Anvil combining or repairing
     * while preventing free overleveling above vanilla max without catalysts.
     */
    @WrapOperation(
            method = "createResult",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/enchantment/Enchantment;getMaxLevel()I"
            )
    )
    private int enchantupgrade$preserveOverlevelInVanillaAnvil(Enchantment enchantment, Operation<Integer> original) {
        int vanillaMax = original.call(enchantment);
        return EnchantUpgradeHelper.getPreservedMaxLevel(
                this.inputSlots.getItem(0),
                this.inputSlots.getItem(1),
                enchantment,
                vanillaMax
        );
    }

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$allowFreeUpgradePickup(Player player, boolean hasStack, CallbackInfoReturnable<Boolean> cir) {
        if (this.euUpgradeMode && hasStack) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "onTake", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$consumeUpgradeCatalyst(Player player, ItemStack stack, CallbackInfo ci) {
        if (!this.euUpgradeMode) {
            return;
        }
        ItemStack right = this.inputSlots.getItem(1);
        int consume = Math.max(1, this.repairItemCountCost);
        this.inputSlots.setItem(0, ItemStack.EMPTY);
        if (!right.isEmpty()) {
            if (right.getCount() > consume) {
                right.shrink(consume);
                this.inputSlots.setItem(1, right);
            } else {
                this.inputSlots.setItem(1, ItemStack.EMPTY);
            }
        }
        this.cost.set(0);
        this.repairItemCountCost = 0;
        this.access.execute((level, pos) -> level.levelEvent(1030, pos, 0));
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
        if (this.euHasRepairConflict && id == EnchantUpgradeHelper.BUTTON_TOGGLE_REPAIR) {
            this.euRepairOverride = !this.euRepairOverride;
            this.createResult();
            this.broadcastChanges();
            return true;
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
    public boolean enchantupgrade$hasRepairConflict() {
        return this.euHasRepairConflict;
    }

    @Override
    public boolean enchantupgrade$isRepairOverride() {
        return this.euRepairOverride;
    }

    @Override
    public ItemStack enchantupgrade$getTargetStack() {
        return this.inputSlots.getItem(0);
    }

    @Override
    public ItemStack enchantupgrade$getCatalystStack() {
        return this.inputSlots.getItem(1);
    }

    @Override
    public void enchantupgrade$setAnvilNonUpgradeState(boolean hasRepairConflict) {
        this.euUpgradeMode = false;
        this.euHasRepairConflict = hasRepairConflict;
        if (!hasRepairConflict) {
            this.euSelectedIndex = 0;
            this.euUpgradeableCount = 0;
            this.euCatalystType = EnchantUpgradeHelper.CATALYST_NONE;
            this.euRepairOverride = false;
        }
    }
}
