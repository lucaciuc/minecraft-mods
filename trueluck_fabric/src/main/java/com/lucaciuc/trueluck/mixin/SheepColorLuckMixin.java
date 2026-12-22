package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.sheep.SheepColorSpawnRules;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SheepColorSpawnRules.class)
public abstract class SheepColorLuckMixin {
    @ModifyReturnValue(method = "getSheepColor", at = @At("RETURN"))
    private static DyeColor trueluck$boostPinkSheep(DyeColor original, Holder<Biome> biome, RandomSource random) {
        float luck = TrueLuckHelper.SHEEP_SPAWN_LUCK.get();
        if (luck > 0.0f && original != DyeColor.PINK) {
            // Base 0.164% -> +1.5% per Luck level (up to 15% at Luck X)
            float pinkChance = Math.min(0.15f, luck * 0.015f);
            if (random.nextFloat() < pinkChance) {
                return DyeColor.PINK;
            }
        }
        return original;
    }
}
