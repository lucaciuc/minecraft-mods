package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.SpawnStateLuckAccess;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.LocalMobCapCalculator;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.PotentialCalculator;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.Optional;

@Mixin(NaturalSpawner.class)
public abstract class NaturalSpawnerLuckMixin {
    /**
     * Stores the modest monster cap bonus derived from the highest Luck player in the dimension.
     */
    @ModifyReturnValue(method = "createState", at = @At("RETURN"))
    private static NaturalSpawner.SpawnState trueluck$attachCapBonus(
            NaturalSpawner.SpawnState state,
            int spawnableChunkCount,
            ServerLevel level,
            NaturalSpawner.ChunkGetter chunkGetter,
            LocalMobCapCalculator capCalculator
    ) {
        if (state instanceof SpawnStateLuckAccess access) {
            float maxLuck = TrueLuckHelper.getMaxLevelPlayerLuck(level);
            int bonus = maxLuck > 0.0f ? Math.min(30, Math.round(maxLuck * 3.0f)) : 0;
            access.trueluck$setMonsterCapBonus(bonus);
        }
        return state;
    }

    /**
     * Prevents passive/friendly creatures (notably Striders in Soul Sand Valley) from eating
     * the shared spawn-cost energy budget when a lucky player is nearby.
     */
    @WrapOperation(
            method = "lambda$createState$0",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/PotentialCalculator;addCharge(Lnet/minecraft/core/BlockPos;D)V"
            )
    )
    private static void trueluck$ignoreFriendlySpawnCharge(
            PotentialCalculator calculator,
            BlockPos pos,
            double charge,
            Operation<Void> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) MobCategory category
    ) {
        if (category.isFriendly() && TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 144.0) > 0.0f) {
            return;
        }
        original.call(calculator, pos, charge);
    }

    /**
     * Shifts biome natural mob spawn weights toward rarer entries (Ghast, Skeleton, Enderman,
     * Witch, Slime, Zombie Villager, etc.) when a lucky player is within 128 blocks.
     */
    @WrapOperation(
            method = "getRandomSpawnMobAt",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/random/WeightedList;getRandom(Lnet/minecraft/util/RandomSource;)Ljava/util/Optional;"
            )
    )
    private static Optional<MobSpawnSettings.SpawnerData> trueluck$shiftMobSpawnWeights(
            WeightedList<MobSpawnSettings.SpawnerData> list,
            RandomSource random,
            Operation<Optional<MobSpawnSettings.SpawnerData>> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) MobCategory category,
            @Local(argsOnly = true) BlockPos pos
    ) {
        if (category != MobCategory.MONSTER) {
            return original.call(list, random);
        }
        List<Weighted<MobSpawnSettings.SpawnerData>> entries = list.unwrap();
        if (entries.size() < 2) {
            return original.call(list, random);
        }
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 128.0);
        if (luck <= 0.0f) {
            return original.call(list, random);
        }
        int minW = Integer.MAX_VALUE;
        int maxW = 0;
        for (Weighted<MobSpawnSettings.SpawnerData> e : entries) {
            int w = e.weight();
            if (w < minW) minW = w;
            if (w > maxW) maxW = w;
        }
        if (minW >= maxW) {
            return original.call(list, random);
        }
        int[] adjusted = new int[entries.size()];
        int total = 0;
        for (int i = 0; i < entries.size(); i++) {
            int aw = TrueLuckHelper.adjustWeightForRarity(entries.get(i).weight(), maxW, luck);
            adjusted[i] = aw;
            total += aw;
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
}
