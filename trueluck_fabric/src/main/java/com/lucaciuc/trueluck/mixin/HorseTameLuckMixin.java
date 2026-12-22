package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.ai.goal.RunAroundLikeCrazyGoal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RunAroundLikeCrazyGoal.class)
public abstract class HorseTameLuckMixin {
    /**
     * Adds an effective temper bonus while riding an untamed Horse/Donkey/Mule/Llama
     * so lucky players tame mounts much faster.
     */
    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/animal/equine/AbstractHorse;getTemper()I"
            )
    )
    private int trueluck$boostHorseTemper(AbstractHorse horse, Operation<Integer> original) {
        int base = original.call(horse);
        if (horse.getFirstPassenger() instanceof Player player) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                return Math.min(horse.getMaxTemper(), base + Math.min(50, Math.round(luck * 4.0f)));
            }
        }
        return base;
    }
}
