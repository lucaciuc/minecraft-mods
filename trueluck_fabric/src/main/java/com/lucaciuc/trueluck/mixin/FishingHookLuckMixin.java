package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FishingHook.class)
public abstract class FishingHookLuckMixin {
    @Shadow
    private int timeUntilLured;

    @Shadow
    public abstract Player getPlayerOwner();

    @Inject(method = "catchingFish", at = @At("TAIL"))
    private void trueluck$speedUpBites(BlockPos pos, CallbackInfo ci) {
        if (this.timeUntilLured <= 20) {
            return;
        }
        Player owner = this.getPlayerOwner();
        if (owner == null) {
            return;
        }
        float luck = owner.getLuck();
        if (luck > 0.0f) {
            float extraTickChance = Math.min(0.65f, luck * 0.08f);
            if (owner.getRandom().nextFloat() < extraTickChance) {
                this.timeUntilLured = Math.max(1, this.timeUntilLured - 1);
            }
        }
    }

    @WrapOperation(
            method = "retrieve",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootTable;getRandomItems(Lnet/minecraft/world/level/storage/loot/LootParams;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"
            )
    )
    private ObjectArrayList<ItemStack> trueluck$bonusFishingCatch(
            LootTable table,
            LootParams params,
            Operation<ObjectArrayList<ItemStack>> original
    ) {
        TrueLuckHelper.IS_FISHING_LOOT.set(true);
        try {
            ObjectArrayList<ItemStack> catches = original.call(table, params);
            Player owner = this.getPlayerOwner();
            if (owner != null) {
                float luck = owner.getLuck();
                if (luck > 0.0f) {
                    float bonusCatchChance = Math.min(0.75f, luck * 0.08f);
                    if (owner.getRandom().nextFloat() < bonusCatchChance) {
                        catches.addAll(original.call(table, params));
                    }
                }
            }
            return catches;
        } finally {
            TrueLuckHelper.IS_FISHING_LOOT.set(false);
        }
    }
}
