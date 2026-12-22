package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PatrolSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PatrolSpawner.class)
public abstract class PatrolSpawnerLuckMixin {
    /**
     * Boosts Pillager Patrol spawn attempts (base 20% -&gt; up to 65% at Luck X).
     */
    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextInt(I)I",
                    ordinal = 1
            )
    )
    private int trueluck$boostPatrolChance(
            RandomSource random,
            int bound,
            Operation<Integer> original,
            @Local(argsOnly = true) ServerLevel level
    ) {
        if (bound == 5 && level != null) {
            float luck = TrueLuckHelper.getMaxLevelPlayerLuck(level);
            if (luck > 0.0f) {
                float chance = Math.min(0.65f, 0.20f + luck * 0.045f);
                return random.nextFloat() < chance ? 0 : 1;
            }
        }
        return original.call(random, bound);
    }
}
