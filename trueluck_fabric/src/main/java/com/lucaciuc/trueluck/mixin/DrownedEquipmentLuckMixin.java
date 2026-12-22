package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.monster.zombie.Drowned;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Drowned.class)
public abstract class DrownedEquipmentLuckMixin {
    /**
     * Increases chance for naturally spawned Drowned near lucky players to hold a Trident (base 6.25%).
     */
    @WrapOperation(
            method = "populateDefaultEquipmentSlots",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F"
            )
    )
    private float trueluck$boostDrownedTridentChance(RandomSource random, Operation<Float> original) {
        float roll = original.call(random);
        Drowned self = (Drowned) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 128.0);
        if (luck > 0.0f) {
            // Vanilla checks roll > 0.9f; nudging upward increases trident/fishing-rod spawn rate up to ~40% at Luck X.
            return Math.min(1.0f, roll + Math.min(0.35f, luck * 0.035f));
        }
        return roll;
    }
}
