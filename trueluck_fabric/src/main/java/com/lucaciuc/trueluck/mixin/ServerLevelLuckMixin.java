package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
public abstract class ServerLevelLuckMixin {
    /**
     * Boosts Skeleton Trap Horse chance during thunderstorm lightning strikes near lucky players.
     */
    @WrapOperation(
            method = "tickThunder",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/DifficultyInstance;getEffectiveDifficulty()F"
            )
    )
    private float trueluck$boostSkeletonTrapDifficulty(
            DifficultyInstance difficulty,
            Operation<Float> original,
            @Local(ordinal = 0) BlockPos lightningPos
    ) {
        float base = original.call(difficulty);
        ServerLevel self = (ServerLevel) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self, lightningPos, 128.0);
        if (luck > 0.0f) {
            // Base chance = effectiveDifficulty * 0.01 (0.75%-6.75%); scale up toward ~30% at Luck X.
            return base * (1.0f + Math.min(luck, 20.0f) * 0.35f);
        }
        return base;
    }

    /**
     * Grants eligible growth &amp; copper oxidation blocks one extra random tick near lucky players (24m).
     */
    @WrapOperation(
            method = "tickChunk",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"
            )
    )
    private void trueluck$extraGrowthRandomTick(
            BlockState state,
            ServerLevel level,
            BlockPos pos,
            RandomSource random,
            Operation<Void> original
    ) {
        original.call(state, level, pos, random);
        if (!TrueLuckHelper.IN_EXTRA_TICK.get() && TrueLuckHelper.isLuckyGrowthBlock(state)) {
            float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 24.0);
            if (luck > 0.0f && random.nextFloat() < Math.min(0.50f, luck * 0.05f)) {
                TrueLuckHelper.IN_EXTRA_TICK.set(true);
                try {
                    BlockState current = level.getBlockState(pos);
                    if (current.isRandomlyTicking() && current.is(state.getBlock())) {
                        current.randomTick(level, pos, random);
                    }
                } finally {
                    TrueLuckHelper.IN_EXTRA_TICK.set(false);
                }
            }
        }
    }
}
