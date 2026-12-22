package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PhantomSpawner.class)
public abstract class PhantomSpawnerLuckMixin {
    /**
     * Gives lucky players a chance to skip Phantom insomnia spawn rolls (up to 60% at Luck X).
     */
    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextInt(I)I",
                    ordinal = 1
            )
    )
    private int trueluck$phantomInsomniaGrace(
            RandomSource random,
            int bound,
            Operation<Integer> original,
            @Local ServerPlayer player
    ) {
        if (player != null) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                float skipChance = Math.min(0.60f, luck * 0.06f);
                if (random.nextFloat() < skipChance) {
                    return 0; // Fails `roll >= 72000` cleanly.
                }
            }
        }
        return original.call(random, bound);
    }
}
