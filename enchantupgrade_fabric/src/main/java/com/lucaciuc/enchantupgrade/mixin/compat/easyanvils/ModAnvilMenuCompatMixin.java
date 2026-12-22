package com.lucaciuc.enchantupgrade.mixin.compat.easyanvils;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.enchantupgrade.EnchantUpgradeHelper;
import com.lucaciuc.enchantupgrade.UpgradeSelectionAccess;
import fuzs.easyanvils.common.world.inventory.ModAnvilMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModAnvilMenu.class)
public abstract class ModAnvilMenuCompatMixin extends AnvilMenu {
    protected ModAnvilMenuCompatMixin(int containerId, Inventory inventory, ContainerLevelAccess access) {
        super(containerId, inventory, access);
    }

    @Shadow
    protected abstract void createVanillaResult();

    /**
     * Routes Enchantment Upgrade operations directly to AnvilMenuMixin (via createVanillaResult)
     * so Easy Anvils respects live < > selection and 0-XP catalyst upgrades without interference.
     */
    @Inject(method = "createAnvilResult()V", at = @At("HEAD"), cancellable = true)
    private void enchantupgrade$routeUpgradeToAnvilMixin(CallbackInfo ci) {
        ItemStack left = this.inputSlots.getItem(0);
        ItemStack right = this.inputSlots.getItem(1);
        boolean conflict = EnchantUpgradeHelper.isAnvilRepairConflict(left, right);
        boolean repairOverride = ((Object) this instanceof UpgradeSelectionAccess access) && access.enchantupgrade$isRepairOverride();

        if ((!conflict || !repairOverride) && EnchantUpgradeHelper.planUpgrade(left, right, 0) != null) {
            this.createVanillaResult();
            ci.cancel();
            return;
        }
        if ((Object) this instanceof UpgradeSelectionAccess access) {
            boolean showConflictToggle = conflict && EnchantUpgradeHelper.planUpgrade(left, right, 0) != null;
            access.enchantupgrade$setAnvilNonUpgradeState(showConflictToggle);
        }
    }

    /**
     * Ensures Easy Anvils's custom anvil calculation also preserves Level VI-X enchantments.
     */
    @WrapOperation(
            method = "createAnvilResult(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Ljava/lang/String;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/enchantment/Enchantment;getMaxLevel()I"
            )
    )
    private int enchantupgrade$preserveOverlevelInEasyAnvils(
            Enchantment enchantment,
            Operation<Integer> original,
            ItemStack primaryItemStack,
            ItemStack secondaryItemStack,
            String itemName
    ) {
        int vanillaMax = original.call(enchantment);
        return EnchantUpgradeHelper.getPreservedMaxLevel(primaryItemStack, secondaryItemStack, enchantment, vanillaMax);
    }
}
