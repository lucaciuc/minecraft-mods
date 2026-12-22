package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrialSpawnerStateAccess;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerConfig;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;

@Mixin(TrialSpawnerState.class)
public abstract class TrialSpawnerStateLuckMixin {
    /**
     * Speeds up the 30-minute Trial Spawner cooldown while in COOLDOWN state near lucky players
     * (up to 2x faster at Luck X: 30 min -&gt; 15 min, without affecting shutter or reward timing).
     */
    @Inject(method = "tickAndGetNext", at = @At("HEAD"))
    private void trueluck$accelerateTrialCooldown(
            BlockPos pos,
            TrialSpawner spawner,
            ServerLevel level,
            CallbackInfoReturnable<TrialSpawnerState> cir
    ) {
        if ((Object) this != TrialSpawnerState.COOLDOWN) {
            return;
        }
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 32.0);
        if (luck > 0.0f && spawner.getStateData() instanceof TrialSpawnerStateAccess access) {
            float extraTickChance = Math.min(1.0f, luck * 0.10f);
            if (level.getRandom().nextFloat() < extraTickChance) {
                access.trueluck$shortenCooldownTick();
            }
        }
    }

    /**
     * Biases Trial Spawner reward table selection toward rarer / Key tables (Trial Key &amp; Ominous Trial Key).
     */
    @WrapOperation(
            method = "tickAndGetNext",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/random/WeightedList;getRandom(Lnet/minecraft/util/RandomSource;)Ljava/util/Optional;"
            )
    )
    private Optional<ResourceKey<LootTable>> trueluck$boostTrialKeyRewardTable(
            WeightedList<ResourceKey<LootTable>> list,
            RandomSource random,
            Operation<Optional<ResourceKey<LootTable>>> original,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) ServerLevel level
    ) {
        List<Weighted<ResourceKey<LootTable>>> entries = list.unwrap();
        if (entries.size() < 2) {
            return original.call(list, random);
        }
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 32.0);
        if (luck <= 0.0f) {
            return original.call(list, random);
        }
        int maxW = 0;
        for (Weighted<ResourceKey<LootTable>> e : entries) {
            if (e.weight() > maxW) {
                maxW = e.weight();
            }
        }
        float clamped = Math.min(luck, 20.0f);
        int[] adjusted = new int[entries.size()];
        int total = 0;
        for (int i = 0; i < entries.size(); i++) {
            Weighted<ResourceKey<LootTable>> entry = entries.get(i);
            int w = TrueLuckHelper.adjustWeightForRarity(entry.weight(), maxW, luck);
            String path = entry.value().identifier().getPath();
            if (path.contains("key")) {
                w = Math.max(1, Math.round(w * (1.0f + clamped * 0.12f)));
            }
            adjusted[i] = w;
            total += w;
        }
        if (total <= 0) {
            return original.call(list, random);
        }
        int roll = random.nextInt(total);
        for (int i = 0; i < entries.size(); i++) {
            roll -= adjusted[i];
            if (roll < 0) {
                return Optional.of(entries.get(i).value());
            }
        }
        return original.call(list, random);
    }

    /**
     * Shortens the delay between Trial Spawner wave spawns for participating lucky players (-4%/lvl, cap -40%).
     */
    @WrapOperation(
            method = "lambda$tickAndGetNext$0",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerConfig;ticksBetweenSpawn()I"
            )
    )
    private static int trueluck$speedUpTrialWaveSpawns(
            TrialSpawnerConfig config,
            Operation<Integer> original,
            @Local(argsOnly = true) TrialSpawnerStateData data,
            @Local(argsOnly = true) ServerLevel level
    ) {
        int base = original.call(config);
        if (base <= 10 || !(data instanceof TrialSpawnerStateAccess access)) {
            return base;
        }
        float luck = access.trueluck$getMaxDetectedPlayerLuck(level);
        if (luck > 0.0f) {
            float factor = 1.0f - Math.min(0.40f, luck * 0.04f);
            return Math.max(10, Math.round(base * factor));
        }
        return base;
    }
}
