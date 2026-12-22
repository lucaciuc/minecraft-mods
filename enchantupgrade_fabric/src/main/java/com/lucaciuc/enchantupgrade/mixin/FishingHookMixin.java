package com.lucaciuc.enchantupgrade.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.projectile.FishingHook;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FishingHook.class)
public abstract class FishingHookMixin {
    @Shadow
    private int timeUntilLured;

    /**
     * Prevents Lure VI-X from subtracting >= 600 ticks and driving timeUntilLured <= 0
     * (which would infinitely re-roll without ever attracting a fish).
     */
    @WrapOperation(
            method = "catchingFish",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/projectile/FishingHook;lureSpeed:I",
                    opcode = Opcodes.GETFIELD
            )
    )
    private int enchantupgrade$clampLureReduction(FishingHook instance, Operation<Integer> original) {
        int rawLure = original.call(instance);
        int maxSafe = Math.max(0, this.timeUntilLured - 20);
        return Math.min(rawLure, maxSafe);
    }
}
