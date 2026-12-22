package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.parrot.Parrot;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Parrot.class)
public abstract class ParrotTameLuckMixin {
    @WrapOperation(
            method = "mobInteract",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"
            )
    )
    private int trueluck$easierParrotTame(RandomSource random, int bound, Operation<Integer> original, @Local(argsOnly = true) Player player) {
        if (player != null && bound == 10) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                float chance = Math.min(1.0f, 0.10f + luck * 0.09f);
                return random.nextFloat() < chance ? 0 : 1;
            }
        }
        return original.call(random, bound);
    }
}
