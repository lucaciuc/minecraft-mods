package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SpawnData;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Optional;

@Mixin(BaseSpawner.class)
public abstract class BaseSpawnerLuckMixin {
    @Shadow
    private int spawnDelay;

    @Shadow
    private int requiredPlayerRange;

    /**
     * Extends monster spawner activation range by +1 block per Luck level (up to +16 blocks, e.g. 16 -&gt; 26 at Luck X).
     */
    @WrapOperation(
            method = "isNearPlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;hasNearbyAlivePlayer(DDDD)Z"
            )
    )
    private boolean trueluck$extendActivationRange(
            Level level,
            double x,
            double y,
            double z,
            double baseRange,
            Operation<Boolean> original
    ) {
        if (original.call(level, x, y, z, baseRange)) {
            return true;
        }
        double maxSearch = baseRange + 16.0;
        double maxSearchSqr = maxSearch * maxSearch;
        List<? extends Player> players = level.players();
        for (int i = 0, n = players.size(); i < n; i++) {
            Player p = players.get(i);
            if (!p.isAlive() || p.isSpectator()) {
                continue;
            }
            double dSqr = p.distanceToSqr(x, y, z);
            if (dSqr <= maxSearchSqr) {
                float luck = p.getLuck();
                if (luck > 0.0f) {
                    double extended = baseRange + Math.min(16.0, luck);
                    if (dSqr <= extended * extended) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Increases mobs spawned per wave (+1 at Luck III, +2 at Luck VII, +3 at Luck XI+, capped at +3).
     */
    @WrapOperation(
            method = "serverTick",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/level/BaseSpawner;spawnCount:I",
                    opcode = Opcodes.GETFIELD
            )
    )
    private int trueluck$boostSpawnCount(
            BaseSpawner instance,
            Operation<Integer> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        int base = original.call(instance);
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, Math.max(this.requiredPlayerRange + 16, 32));
        if (luck > 0.0f) {
            int bonus = Math.min(3, (int) Math.floor((luck + 1.0f) / 4.0f));
            return base + bonus;
        }
        return base;
    }

    /**
     * Raises the spawner's nearby entity cap (+1 per 2 Luck, capped at +6, e.g. 6 -&gt; 11 at Luck X).
     */
    @WrapOperation(
            method = "serverTick",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/level/BaseSpawner;maxNearbyEntities:I",
                    opcode = Opcodes.GETFIELD
            )
    )
    private int trueluck$boostMaxNearbyEntities(
            BaseSpawner instance,
            Operation<Integer> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        int base = original.call(instance);
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, Math.max(this.requiredPlayerRange + 16, 32));
        if (luck > 0.0f) {
            int bonus = Math.min(6, Math.round(luck * 0.5f));
            return base + bonus;
        }
        return base;
    }

    /**
     * Shifts weighted multi-mob spawnPotentials toward rarer entries near lucky players.
     */
    @WrapOperation(
            method = "delay",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/random/WeightedList;getRandom(Lnet/minecraft/util/RandomSource;)Ljava/util/Optional;"
            )
    )
    private Optional<SpawnData> trueluck$shiftSpawnerPotentials(
            WeightedList<SpawnData> list,
            RandomSource random,
            Operation<Optional<SpawnData>> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        List<Weighted<SpawnData>> entries = list.unwrap();
        if (entries.size() < 2) {
            return original.call(list, random);
        }
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, Math.max(this.requiredPlayerRange + 16, 32));
        if (luck <= 0.0f) {
            return original.call(list, random);
        }
        int minW = Integer.MAX_VALUE;
        int maxW = 0;
        for (Weighted<SpawnData> e : entries) {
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

    /**
     * Shortens the delay between spawner waves by up to 50% (45% shorter at Luck X, floor 40 ticks / 2s).
     */
    @Inject(method = "delay", at = @At("TAIL"))
    private void trueluck$shortenSpawnDelay(Level level, BlockPos pos, CallbackInfo ci) {
        if (this.spawnDelay <= 40) {
            return;
        }
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, Math.max(this.requiredPlayerRange + 16, 32));
        if (luck > 0.0f) {
            float factor = 1.0f - Math.min(0.50f, luck * 0.045f);
            this.spawnDelay = Math.max(40, Math.round(this.spawnDelay * factor));
        }
    }
}
