package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrownEgg.class)
public abstract class ThrownEggLuckMixin {
    @WrapOperation(
            method = "onHit",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"
            )
    )
    private int trueluck$boostEggHatch(RandomSource random, int bound, Operation<Integer> original) {
        ThrownEgg self = (ThrownEgg) (Object) this;
        if (self.getOwner() instanceof Player player) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                if (bound == 8) {
                    // Base 12.5% -> up to 40% at Luck X
                    float chance = Math.min(0.40f, 0.125f + luck * 0.0275f);
                    return random.nextFloat() < chance ? 0 : 1;
                }
                if (bound == 32) {
                    // Base 3.125% for 4 chicks -> up to 35% at Luck X
                    float chance = Math.min(0.35f, 0.03125f + luck * 0.032f);
                    return random.nextFloat() < chance ? 0 : 1;
                }
            }
        }
        return original.call(random, bound);
    }
}
