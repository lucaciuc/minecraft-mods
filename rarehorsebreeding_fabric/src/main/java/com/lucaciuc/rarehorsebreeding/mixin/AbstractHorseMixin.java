package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.rarehorsebreeding.RareBreeding;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Horses, Donkeys and Llamas have their own rule. Whatever is left never mates, although the game knows its foals. */
@Mixin(AbstractHorse.class)
public abstract class AbstractHorseMixin {
    @ModifyReturnValue(method = "canMate", at = @At("RETURN"))
    private boolean rarehorsebreeding$canMate(boolean original, Animal partner) {
        return original || RareBreeding.canMate((AbstractHorse) (Object) this, partner);
    }
}
