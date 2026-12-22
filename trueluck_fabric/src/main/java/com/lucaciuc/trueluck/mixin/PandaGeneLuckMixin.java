package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.panda.Panda;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Panda.Gene.class)
public abstract class PandaGeneLuckMixin {
    /**
     * Boosts rare Panda genes (Brown, Weak, Playful) when spawning near a lucky player.
     */
    @ModifyReturnValue(method = "getRandom", at = @At("RETURN"))
    private static Panda.Gene trueluck$boostRarePandaGenes(Panda.Gene original, RandomSource random) {
        float luck = TrueLuckHelper.PANDA_SPAWN_LUCK.get();
        if (luck > 0.0f && original == Panda.Gene.NORMAL) {
            float rareChance = Math.min(0.25f, luck * 0.025f);
            if (random.nextFloat() < rareChance) {
                float pick = random.nextFloat();
                if (pick < 0.45f) {
                    return Panda.Gene.BROWN;
                } else if (pick < 0.75f) {
                    return Panda.Gene.PLAYFUL;
                }
                return Panda.Gene.WEAK;
            }
        }
        return original;
    }
}
