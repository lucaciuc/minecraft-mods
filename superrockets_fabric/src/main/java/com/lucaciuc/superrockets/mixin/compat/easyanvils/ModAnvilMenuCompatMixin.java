package com.lucaciuc.superrockets.mixin.compat.easyanvils;

import com.lucaciuc.superrockets.SuperRocketHelper;
import fuzs.easyanvils.common.world.inventory.ModAnvilMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes Super Rockets anvil stacking through AnvilMenuMixin when Easy Anvils is installed. */
@Mixin(ModAnvilMenu.class)
public abstract class ModAnvilMenuCompatMixin extends AnvilMenu {
    protected ModAnvilMenuCompatMixin(int containerId, Inventory inventory, ContainerLevelAccess access) {
        super(containerId, inventory, access);
    }

    @Shadow
    protected abstract void createVanillaResult();

    @Inject(method = "createAnvilResult()V", at = @At("HEAD"), cancellable = true)
    private void superrockets$routeToVanillaResult(CallbackInfo ci) {
        ItemStack left = this.inputSlots.getItem(0);
        ItemStack right = this.inputSlots.getItem(1);
        if (SuperRocketHelper.planAnvil(left, right) != null) {
            this.createVanillaResult();
            ci.cancel();
        }
    }
}
