package com.armoredelytra.mixin;

import com.armoredelytra.ArmoredElytraHelper;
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
 * Lets players combine any Chestplate + Elytra (in either slot order) in an Anvil, merging
 * enchantments, durability, armor trims, dye color, and optional custom renaming.
 * Automatically detected and honored by Easy Anvils via its BuiltInAnvilMenu comparison!
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMixin extends ItemCombinerMenu {
    @Shadow
    @Final
    private DataSlot cost;

    @Shadow
    private int repairItemCountCost;

    @Shadow
    private String itemName;

    @Shadow
    private boolean onlyRenaming;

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
    private void armoredelytra$combineInAnvil(CallbackInfo ci) {
        ItemStack left = this.inputSlots.getItem(0);
        ItemStack right = this.inputSlots.getItem(1);
        if (left.isEmpty() || right.isEmpty()) {
            return;
        }

        ItemStack chestplate;
        ItemStack elytra;
        if (ArmoredElytraHelper.isCombinableChestplate(left) && ArmoredElytraHelper.isPlainElytra(right)) {
            chestplate = left;
            elytra = right;
        } else if (ArmoredElytraHelper.isPlainElytra(left) && ArmoredElytraHelper.isCombinableChestplate(right)) {
            chestplate = right;
            elytra = left;
        } else {
            return;
        }

        ArmoredElytraHelper.CombineResult combined = ArmoredElytraHelper.combine(chestplate, elytra, this.itemName);
        if (combined.result().isEmpty()) {
            return;
        }

        this.repairItemCountCost = 0;
        this.onlyRenaming = false;
        this.cost.set(combined.xpCost());
        this.resultSlots.setItem(0, combined.result());
        this.broadcastChanges();
        ci.cancel();
    }
}
