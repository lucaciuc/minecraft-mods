package com.lucaciuc.enchantextractor.mixin;

import com.lucaciuc.enchantextractor.EnchantExtractorHelper;
import com.lucaciuc.enchantextractor.GrindstoneExtractorAccess;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.inventory.GrindstoneMenu$4")
public abstract class GrindstoneResultSlotMixin extends Slot {
    @Shadow
    @Final
    GrindstoneMenu this$0;

    @Shadow
    @Final
    ContainerLevelAccess val$access;

    public GrindstoneResultSlotMixin(Container container, int slot, int x, int y, Slot.Section section) {
        super(container, slot, x, y, section);
    }

    @Override
    public boolean mayPickup(Player player) {
        GrindstoneExtractorAccess access = (GrindstoneExtractorAccess) this.this$0;
        if (access.enchantextractor$isExtractionMode()) {
            return player.hasInfiniteMaterials() || player.experienceLevel >= access.enchantextractor$getXpCost();
        }
        return super.mayPickup(player);
    }

    @Inject(method = "onTake", at = @At("HEAD"), cancellable = true)
    private void enchantextractor$handleExtractionTake(Player player, ItemStack takenStack, CallbackInfo ci) {
        GrindstoneExtractorAccess menuAccess = (GrindstoneExtractorAccess) this.this$0;
        Container repairSlots = menuAccess.enchantextractor$getRepairSlots();
        EnchantExtractorHelper.ExtractionPlan plan = EnchantExtractorHelper.plan(repairSlots, menuAccess.enchantextractor$getSelectedIndex());
        if (plan == null) {
            return;
        }

        if (!player.level().isClientSide()) {
            if (!player.hasInfiniteMaterials()) {
                player.giveExperienceLevels(-plan.xpCost());
            }
            this.val$access.execute((level, pos) ->
                    level.playSound(null, pos, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.8f, 1.15f)
            );
        }

        ItemStack remainder = EnchantExtractorHelper.createRemainderSource(plan);
        ItemStack source = plan.sourceStack();
        if (source.getCount() <= 1) {
            repairSlots.setItem(plan.sourceSlot(), remainder);
        } else {
            ItemStack shrunkSource = source.copy();
            shrunkSource.shrink(1);
            repairSlots.setItem(plan.sourceSlot(), shrunkSource);
            if (!player.level().isClientSide() && !player.getInventory().add(remainder)) {
                Block.popResource(player.level(), player.blockPosition(), remainder);
            }
        }

        ItemStack book = plan.bookStack();
        if (book.getCount() <= 1) {
            repairSlots.setItem(plan.bookSlot(), ItemStack.EMPTY);
        } else {
            ItemStack shrunkBook = book.copy();
            shrunkBook.shrink(1);
            repairSlots.setItem(plan.bookSlot(), shrunkBook);
        }

        menuAccess.enchantextractor$refreshResult();
        ci.cancel();
    }
}
