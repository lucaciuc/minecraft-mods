package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.camel.Camel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Camel.class)
public abstract class CamelMixin {
    /** A Camel Husk counts as a Camel in the code, and now that it can fall in love the two must not mix. */
    @ModifyReturnValue(method = "canMate", at = @At("RETURN"))
    private boolean rarehorsebreeding$ownKindOnly(boolean original, Animal partner) {
        return original && partner.getType() == ((Camel) (Object) this).getType();
    }
}
