package com.lucaciuc.superrockets.mixin;

import com.lucaciuc.superrockets.SuperRocketHelper;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds fast Anvil stacking for Super Rockets (up to a full stack of 64 Firework Stars per click,
 * Rocket + Rocket merging, or Gunpowder flight-duration boosts) with exact material conservation
 * and preserved anvil renaming. Zero conflict with Enchantment Upgrade.
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMixin extends ItemCombinerMenu {
    @Shadow
    private int repairItemCountCost;

    @Shadow
    private String itemName;

    @Shadow
    private boolean onlyRenaming;

    @Shadow
    @Final
    private DataSlot cost;

    protected AnvilMenuMixin(
            MenuType<?> menuType,
            int containerId,
            Inventory inventory,
            ContainerLevelAccess access,
            ItemCombinerMenuSlotDefinition slotDefinition
    ) {
        super(menuType, containerId, inventory, access, slotDefinition);
    }

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void superrockets$handleAnvilStacking(CallbackInfo ci) {
        ItemStack left = this.inputSlots.getItem(0);
        ItemStack right = this.inputSlots.getItem(1);
        SuperRocketHelper.AnvilPlan plan = SuperRocketHelper.planAnvil(left, right);
        if (plan == null) {
            return;
        }
        ItemStack out = plan.result();
        if (this.itemName != null) {
            if (!StringUtil.isBlank(this.itemName)) {
                if (!this.itemName.equals(left.getHoverName().getString())) {
                    out.set(DataComponents.CUSTOM_NAME, Component.literal(this.itemName));
                }
            } else if (left.has(DataComponents.CUSTOM_NAME)) {
                out.remove(DataComponents.CUSTOM_NAME);
            }
        }

        this.onlyRenaming = false;
        this.repairItemCountCost = plan.rightConsume();
        this.cost.set(plan.xpCost());
        this.resultSlots.setItem(0, out);
        this.broadcastChanges();
        ci.cancel();
    }
}
