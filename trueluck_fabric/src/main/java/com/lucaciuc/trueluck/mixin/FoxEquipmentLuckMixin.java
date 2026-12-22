package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.fox.Fox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Fox.class)
public abstract class FoxEquipmentLuckMixin {
    /**
     * Boosts chance for foxes spawning near lucky players to hold a mouth item (base 20% -&gt; up to 75%)
     * and biases the held item toward Emeralds (base 5% -&gt; up to 30%).
     */
    @WrapOperation(
            method = "populateDefaultEquipmentSlots",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F",
                    ordinal = 0
            )
    )
    private float trueluck$boostFoxHeldItemChance(RandomSource random, Operation<Float> original) {
        float roll = original.call(random);
        Fox self = (Fox) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 128.0);
        if (luck > 0.0f) {
            return Math.max(0.0f, roll - Math.min(0.55f, luck * 0.055f));
        }
        return roll;
    }

    @WrapOperation(
            method = "populateDefaultEquipmentSlots",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F",
                    ordinal = 1
            )
    )
    private float trueluck$boostFoxEmeraldChance(RandomSource random, Operation<Float> original) {
        float roll = original.call(random);
        Fox self = (Fox) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 128.0);
        if (luck > 0.0f) {
            return Math.max(0.0f, roll - Math.min(0.25f, luck * 0.025f));
        }
        return roll;
    }
}
