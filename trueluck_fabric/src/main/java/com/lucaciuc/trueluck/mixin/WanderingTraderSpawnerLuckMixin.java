package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTraderSpawner;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WanderingTraderSpawner.class)
public abstract class WanderingTraderSpawnerLuckMixin {
    /**
     * Vanilla discards 90% of successful Wandering Trader spawn attempts (`nextInt(10) != 0`).
     * Positive Luck boosts the pass rate from 10% up to 75% at Luck X.
     */
    @WrapOperation(
            method = "spawn",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"
            )
    )
    private int trueluck$boostTraderSpawnPassRate(
            RandomSource random,
            int bound,
            Operation<Integer> original,
            @Local Player player
    ) {
        if (bound == 10 && player != null) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                float chance = Math.min(0.75f, 0.10f + luck * 0.065f);
                return random.nextFloat() < chance ? 0 : 1;
            }
        }
        return original.call(random, bound);
    }
}
