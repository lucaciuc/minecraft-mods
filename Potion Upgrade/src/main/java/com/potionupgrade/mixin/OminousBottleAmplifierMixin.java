package com.potionupgrade.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import com.potionupgrade.PotionUpgrades;
import net.minecraft.world.item.component.OminousBottleAmplifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Widens OminousBottleAmplifier.CODEC from 0..4 (I..V) to 0..9 (I..X) so upgraded bottles save and load cleanly. */
@Mixin(OminousBottleAmplifier.class)
public abstract class OminousBottleAmplifierMixin {

    @WrapOperation(
            method = "<clinit>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/ExtraCodecs;intRange(II)Lcom/mojang/serialization/Codec;"
            )
    )
    private static Codec<Integer> potionupgrade$allowUpToLevelX(int min, int max, Operation<Codec<Integer>> original) {
        return original.call(min, PotionUpgrades.MAX_AMPLIFIER);
    }
}
