package com.lucaciuc.pocketshulker.mixin.client;

import com.lucaciuc.pocketshulker.PocketShulkerHelper;
import com.lucaciuc.pocketshulker.PocketShulkerPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin<T extends AbstractContainerMenu> {
    @Shadow
    @Final
    protected T menu;

    @Shadow
    protected abstract SlotWidget getHoveredSlot();

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void pocketshulker$rightClickOpenShulker(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (!event.isRightMouse() || !this.menu.getCarried().isEmpty()) {
            return;
        }
        SlotWidget hovered = this.getHoveredSlot();
        if (hovered == null) {
            return;
        }
        Slot slot = hovered.slot();
        if (slot == null || !(slot.container instanceof Inventory)) {
            return;
        }
        if (!PocketShulkerHelper.isShulkerBox(slot.getItem())) {
            return;
        }
        int invSlot = slot.getContainerSlot();
        if (PocketShulkerHelper.isValidPlayerInventorySlot(invSlot)
                && ClientPlayNetworking.canSend(PocketShulkerPayloads.OpenPocketShulkerPayload.TYPE)) {
            ClientPlayNetworking.send(new PocketShulkerPayloads.OpenPocketShulkerPayload(invSlot));
            cir.setReturnValue(true);
        }
    }
}
