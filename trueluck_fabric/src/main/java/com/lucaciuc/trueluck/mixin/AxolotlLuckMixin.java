package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Axolotl.class)
public abstract class AxolotlLuckMixin {
    /**
     * Boosts the rare Blue Axolotl breeding mutation (base 1/1200 -&gt; up to 5% at Luck X).
     */
    @WrapOperation(
            method = "getBreedOffspring",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/animal/axolotl/Axolotl;useRareVariant(Lnet/minecraft/util/RandomSource;)Z"
            )
    )
    private boolean trueluck$boostBlueAxolotl(RandomSource random, Operation<Boolean> original, ServerLevel level, AgeableMob partner) {
        if (original.call(random)) {
            return true;
        }
        Axolotl self = (Axolotl) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, self, 24.0);
        if (luck > 0.0f) {
            float chance = Math.min(0.05f, luck * 0.005f);
            return random.nextFloat() < chance;
        }
        return false;
    }
}
