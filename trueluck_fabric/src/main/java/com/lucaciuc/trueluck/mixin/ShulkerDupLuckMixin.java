package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.monster.Shulker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Shulker.class)
public abstract class ShulkerDupLuckMixin {
    /**
     * Reduces the crowding failure chance when a Shulker is hit by a Shulker bullet near a lucky player (up to 60% reduction at Luck X).
     */
    @WrapOperation(
            method = "hitByShulkerBullet",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F"
            )
    )
    private float trueluck$boostShulkerDuplication(RandomSource random, Operation<Float> original) {
        float roll = original.call(random);
        Shulker self = (Shulker) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 48.0);
        if (luck > 0.0f) {
            // Vanilla fails if roll < ((nearbyShulkers - 1) / 5.0f). Raising roll lowers failure rate.
            return Math.min(1.0f, roll + Math.min(0.55f, luck * 0.055f));
        }
        return roll;
    }
}
