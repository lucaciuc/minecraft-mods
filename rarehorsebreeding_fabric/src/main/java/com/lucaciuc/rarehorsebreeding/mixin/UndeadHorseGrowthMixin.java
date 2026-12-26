package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.equine.SkeletonHorse;
import net.minecraft.world.entity.animal.equine.ZombieHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Undead foals stay small forever in the game. Here they grow up like any other foal. */
@Mixin({SkeletonHorse.class, ZombieHorse.class})
public abstract class UndeadHorseGrowthMixin {
    @ModifyReturnValue(method = "canAgeUp", at = @At("RETURN"))
    private boolean rarehorsebreeding$growUp(boolean original) {
        AgeableMob self = (AgeableMob) (Object) this;
        return original || self.isBaby() && !self.isAgeLocked();
    }
}
