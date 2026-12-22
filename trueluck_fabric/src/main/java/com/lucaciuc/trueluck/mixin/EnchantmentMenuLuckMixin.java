package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnchantmentMenu.class)
public abstract class EnchantmentMenuLuckMixin {
    @Unique
    private Player trueluck$player;

    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("TAIL"))
    private void trueluck$capturePlayer(int containerId, Inventory inventory, ContainerLevelAccess access, CallbackInfo ci) {
        this.trueluck$player = inventory.player;
    }

    @Inject(method = "slotsChanged", at = @At("HEAD"))
    private void trueluck$pushLuckSlotsChanged(Container container, CallbackInfo ci) {
        if (this.trueluck$player != null) {
            TrueLuckHelper.ENCHANTING_LUCK.set(Math.max(0.0f, this.trueluck$player.getLuck()));
        }
    }

    @Inject(method = "slotsChanged", at = @At("RETURN"))
    private void trueluck$popLuckSlotsChanged(Container container, CallbackInfo ci) {
        TrueLuckHelper.ENCHANTING_LUCK.set(0.0f);
    }

    @Inject(method = "clickMenuButton", at = @At("HEAD"))
    private void trueluck$pushLuckClick(Player player, int id, CallbackInfoReturnable<Boolean> cir) {
        TrueLuckHelper.ENCHANTING_LUCK.set(Math.max(0.0f, player.getLuck()));
    }

    @Inject(method = "clickMenuButton", at = @At("RETURN"))
    private void trueluck$popLuckClick(Player player, int id, CallbackInfoReturnable<Boolean> cir) {
        TrueLuckHelper.ENCHANTING_LUCK.set(0.0f);
    }
}
