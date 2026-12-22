package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrueLuckHelper;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Injects the highest nearby player's positive Luck (within 32m) into Trial Spawner reward ejections
 * and grants a chance for a bonus Trial Key / Ominous Trial Key when one is awarded.
 */
@Mixin(TrialSpawner.class)
public abstract class TrialSpawnerLuckMixin {
    @WrapOperation(
            method = "ejectReward",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;create(Lnet/minecraft/util/context/ContextKeySet;)Lnet/minecraft/world/level/storage/loot/LootParams;"
            )
    )
    private LootParams trueluck$passTrialSpawnerLuck(
            LootParams.Builder builder,
            ContextKeySet keySet,
            Operation<LootParams> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 32.0);
        if (luck > 0.0f) {
            builder.withLuck(luck);
        }
        return original.call(builder, keySet);
    }

    @WrapOperation(
            method = "ejectReward",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootTable;getRandomItems(Lnet/minecraft/world/level/storage/loot/LootParams;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"
            )
    )
    private ObjectArrayList<ItemStack> trueluck$chanceBonusTrialKey(
            LootTable table,
            LootParams params,
            Operation<ObjectArrayList<ItemStack>> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        ObjectArrayList<ItemStack> drops = original.call(table, params);
        if (drops.isEmpty()) {
            return drops;
        }
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 32.0);
        if (luck <= 0.0f) {
            return drops;
        }
        float bonusKeyChance = Math.min(0.45f, luck * 0.045f);
        for (int i = 0, n = drops.size(); i < n; i++) {
            ItemStack stack = drops.get(i);
            if ((stack.is(Items.TRIAL_KEY) || stack.is(Items.OMINOUS_TRIAL_KEY))
                    && stack.getCount() < stack.getMaxStackSize()
                    && level.getRandom().nextFloat() < bonusKeyChance) {
                stack.grow(1);
                break;
            }
        }
        return drops;
    }
}
