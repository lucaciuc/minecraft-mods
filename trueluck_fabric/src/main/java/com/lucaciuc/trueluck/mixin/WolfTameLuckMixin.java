package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Wolf.class)
public abstract class WolfTameLuckMixin {
    @WrapOperation(
            method = "tryToTame",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"
            )
    )
    private int trueluck$easierWolfTame(RandomSource random, int bound, Operation<Integer> original, @Local(argsOnly = true) Player player) {
        if (player != null && bound == 3) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                float chance = Math.min(1.0f, (1.0f / 3.0f) + luck * 0.07f);
                return random.nextFloat() < chance ? 0 : 1;
            }
        }
        return original.call(random, bound);
    }
}
