package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.feline.Cat;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.world.entity.animal.feline.Cat$CatRelaxOnOwnerGoal")
public abstract class CatMorningGiftLuckMixin {
    @Shadow
    private Player ownerPlayer;

    /**
     * Raises the cat morning gift trigger probability (base 70% -&gt; 100% at Luck X).
     */
    @WrapOperation(
            method = "stop",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F"
            )
    )
    private float trueluck$boostCatMorningGiftChance(RandomSource random, Operation<Float> original) {
        float roll = original.call(random);
        if (this.ownerPlayer != null) {
            float luck = this.ownerPlayer.getLuck();
            if (luck > 0.0f) {
                return Math.max(0.0f, roll - Math.min(0.35f, luck * 0.035f));
            }
        }
        return roll;
    }
}
