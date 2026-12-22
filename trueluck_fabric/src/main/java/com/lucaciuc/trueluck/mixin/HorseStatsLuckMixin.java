package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractHorse.class)
public abstract class HorseStatsLuckMixin {
    @Inject(method = "setOffspringAttributes", at = @At("HEAD"))
    private void trueluck$pushHorseBreedLuck(AgeableMob partner, AbstractHorse child, CallbackInfo ci) {
        AbstractHorse self = (AbstractHorse) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(self.level(), self, 24.0);
        if (luck > 0.0f) {
            TrueLuckHelper.HORSE_BREED_LUCK.set(luck);
        }
    }

    @Inject(method = "setOffspringAttributes", at = @At("RETURN"))
    private void trueluck$popHorseBreedLuck(AgeableMob partner, AbstractHorse child, CallbackInfo ci) {
        if (TrueLuckHelper.HORSE_BREED_LUCK.get() > 0.0f) {
            TrueLuckHelper.HORSE_BREED_LUCK.set(0.0f);
        }
    }

    /**
     * Nudges bred foal attributes (max health, jump strength, speed) upward within vanilla bounds.
     */
    @ModifyReturnValue(method = "createOffspringAttribute", at = @At("RETURN"))
    private static double trueluck$boostFoalStats(
            double original,
            double parentA,
            double parentB,
            double min,
            double max,
            RandomSource random
    ) {
        float luck = TrueLuckHelper.HORSE_BREED_LUCK.get();
        if (luck > 0.0f && max > min) {
            double boost = Math.min(0.10, luck * 0.008) * (max - min);
            return Math.clamp(original + boost, min, max);
        }
        return original;
    }
}
