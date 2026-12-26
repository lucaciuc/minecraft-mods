package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItems.class)
public abstract class FirstPersonHandsAndItemsMixin {
    @Shadow
    private ItemStack mainHandItem;
    @Shadow
    private ItemStack offHandItem;

    /** The game draws only one hand as soon as a crossbow is loaded or a bow is drawn. */
    @ModifyReturnValue(method = "evaluateWhichHandsToRender", at = @At("RETURN"))
    private static FirstPersonHandsAndItemsRenderState.HandRenderSelection dualwield$bothHands(
            FirstPersonHandsAndItemsRenderState.HandRenderSelection original, LocalPlayer player
    ) {
        return DualRanged.isPair(player) ? FirstPersonHandsAndItemsRenderState.HandRenderSelection.RENDER_BOTH_HANDS : original;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void dualwield$noDipOnTick(LocalPlayer player, CallbackInfo ci) {
        this.dualwield$showCurrent(player);
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void dualwield$noDipOnFrame(LocalPlayer player, float partialTicks, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        this.dualwield$showCurrent(player);
    }

    /** Every shot changes the weapon, and the game would lower and raise the hand each time as if it were a new item. */
    @Unique
    private void dualwield$showCurrent(LocalPlayer player) {
        if (DualRanged.isPair(player)) {
            if (ItemStack.isSameItem(this.mainHandItem, player.getMainHandItem())) {
                this.mainHandItem = player.getMainHandItem();
            }
            if (ItemStack.isSameItem(this.offHandItem, player.getOffhandItem())) {
                this.offHandItem = player.getOffhandItem();
            }
        }
    }

    @Inject(method = "itemUsed", at = @At("HEAD"), cancellable = true)
    private void dualwield$noDipOnUse(InteractionHand hand, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && DualRanged.isPair(player)) {
            ci.cancel();
        }
    }
}
