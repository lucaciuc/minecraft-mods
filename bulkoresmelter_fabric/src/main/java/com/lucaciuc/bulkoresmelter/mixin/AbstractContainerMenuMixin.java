package com.lucaciuc.bulkoresmelter.mixin;

import com.lucaciuc.bulkoresmelter.BulkOreSmelterHelper;
import com.lucaciuc.bulkoresmelter.FurnaceClusterAccess;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin {
    @Shadow
    @Final
    public NonNullList<Slot> slots;

    @Unique
    private boolean bosDistributing = false;
    @Unique
    private boolean bosTrackPending = false;
    @Unique
    private int bosBeforeCount = 0;
    @Unique
    private ItemStack bosBeforeItem = ItemStack.EMPTY;
    @Unique
    private int bosBeforeFuelCount = 0;
    @Unique
    private ItemStack bosBeforeFuelItem = ItemStack.EMPTY;
    @Unique
    private int bosBeforeOutCount = 0;
    @Unique
    private ItemStack bosBeforeOutItem = ItemStack.EMPTY;

    @Inject(method = "doClick", at = @At("HEAD"))
    private void bulkoresmelter$beforeClick(int slotIndex, int button, ContainerInput input, Player player, CallbackInfo ci) {
        this.bosTrackPending = false;
        if (this.bosDistributing || !(player instanceof ServerPlayer)) {
            return;
        }
        if (!((Object) this instanceof AbstractFurnaceMenu) || ((Object) this instanceof SmokerMenu)) {
            return;
        }
        if (!((Object) this instanceof FurnaceClusterAccess access) || !access.bulkoresmelter$isGroupEnabled()) {
            return;
        }
        boolean isRelevantClick = (input == ContainerInput.PICKUP && slotIndex >= 0 && slotIndex <= 2)
                || (input == ContainerInput.QUICK_MOVE && slotIndex >= 0);
        if (!isRelevantClick || this.slots.size() < 3) {
            return;
        }
        ItemStack before = this.slots.get(0).getItem();
        this.bosBeforeCount = before.getCount();
        this.bosBeforeItem = before.isEmpty() ? ItemStack.EMPTY : before.copyWithCount(1);
        ItemStack beforeFuel = this.slots.get(1).getItem();
        this.bosBeforeFuelCount = beforeFuel.getCount();
        this.bosBeforeFuelItem = beforeFuel.isEmpty() ? ItemStack.EMPTY : beforeFuel.copyWithCount(1);
        ItemStack beforeOut = this.slots.get(2).getItem();
        this.bosBeforeOutCount = beforeOut.getCount();
        this.bosBeforeOutItem = beforeOut.isEmpty() ? ItemStack.EMPTY : beforeOut.copyWithCount(1);
        this.bosTrackPending = true;
    }

    @Inject(method = "doClick", at = @At("RETURN"))
    private void bulkoresmelter$afterClick(int slotIndex, int button, ContainerInput input, Player player, CallbackInfo ci) {
        if (!this.bosTrackPending) {
            return;
        }
        this.bosTrackPending = false;
        if (this.bosDistributing || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (!((Object) this instanceof AbstractFurnaceMenu furnaceMenu) || !((Object) this instanceof FurnaceClusterAccess access)) {
            return;
        }
        this.bosDistributing = true;
        try {
            boolean handled = BulkOreSmelterHelper.tryDistribute(serverPlayer, furnaceMenu, access, this.bosBeforeCount, this.bosBeforeItem);
            if (!handled) {
                handled = BulkOreSmelterHelper.tryDistributeFuel(serverPlayer, furnaceMenu, access, this.bosBeforeFuelCount, this.bosBeforeFuelItem);
            }
            if (!handled) {
                BulkOreSmelterHelper.tryCollect(
                        serverPlayer, furnaceMenu, access,
                        this.bosBeforeCount, this.bosBeforeItem,
                        this.bosBeforeFuelCount, this.bosBeforeFuelItem,
                        this.bosBeforeOutCount, this.bosBeforeOutItem
                );
            }
            access.bulkoresmelter$refreshClusterSize();
        } finally {
            this.bosDistributing = false;
        }
    }
}
