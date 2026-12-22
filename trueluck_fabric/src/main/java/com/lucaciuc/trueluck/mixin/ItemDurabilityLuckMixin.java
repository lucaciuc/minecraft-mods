package com.lucaciuc.trueluck.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(ItemStack.class)
public abstract class ItemDurabilityLuckMixin {
    @Inject(
            method = "hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void trueluck$chanceToSaveDurability(
            int amount,
            ServerLevel level,
            @Nullable ServerPlayer player,
            Consumer<ItemStack> onBreak,
            CallbackInfo ci
    ) {
        if (player == null || amount <= 0) {
            return;
        }
        float luck = player.getLuck();
        if (luck > 0.0f) {
            float saveChance = Math.min(0.30f, luck * 0.02f);
            if (level.getRandom().nextFloat() < saveChance) {
                ci.cancel();
            }
        }
    }
}
