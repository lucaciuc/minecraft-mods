package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.rarehorsebreeding.RareBreeding;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.camel.CamelHusk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Undoes everything that keeps a Camel Husk from breeding. Its food, Rabbit's Foot, does the rest. */
@Mixin(CamelHusk.class)
public abstract class CamelHuskMixin {
    @ModifyReturnValue(method = "canFallInLove", at = @At("RETURN"))
    private boolean rarehorsebreeding$canFallInLove(boolean original) {
        return original || !((CamelHusk) (Object) this).isInLove();
    }

    @ModifyReturnValue(method = "canBeABaby", at = @At("RETURN"))
    private boolean rarehorsebreeding$canBeABaby(boolean original) {
        return true;
    }

    @ModifyReturnValue(method = "canMate", at = @At("RETURN"))
    private boolean rarehorsebreeding$canMate(boolean original, Animal partner) {
        return original || RareBreeding.canMate((CamelHusk) (Object) this, partner);
    }

    @ModifyReturnValue(
            method = "getBreedOffspring(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/AgeableMob;)Lnet/minecraft/world/entity/animal/camel/Camel;",
            at = @At("RETURN")
    )
    private Camel rarehorsebreeding$createFoal(Camel original, ServerLevel level, AgeableMob partner) {
        return original != null ? original : EntityTypes.CAMEL_HUSK.create(level, EntitySpawnReason.BREEDING);
    }
}
