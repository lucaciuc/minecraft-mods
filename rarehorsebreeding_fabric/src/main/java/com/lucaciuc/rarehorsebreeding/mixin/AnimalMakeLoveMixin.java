package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.AnimalMakeLove;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Camel Husks think like Camels and so only look for Camels. Who fits whom is still up to canMate. */
@Mixin(AnimalMakeLove.class)
public abstract class AnimalMakeLoveMixin {
    @WrapOperation(
            method = "lambda$findValidBreedPartner$0",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;is(Ljava/lang/Object;)Z")
    )
    private boolean rarehorsebreeding$findHusks(LivingEntity entity, Object type, Operation<Boolean> original) {
        return original.call(entity, type) || type == EntityTypes.CAMEL && original.call(entity, EntityTypes.CAMEL_HUSK);
    }

    @WrapOperation(
            method = "hasBreedTargetOfRightType",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/AgeableMob;is(Ljava/lang/Object;)Z")
    )
    private boolean rarehorsebreeding$keepHusks(AgeableMob entity, Object type, Operation<Boolean> original) {
        return original.call(entity, type) || type == EntityTypes.CAMEL && original.call(entity, EntityTypes.CAMEL_HUSK);
    }
}
