package com.lucaciuc.dualwield.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
    @Accessor("attackStrengthTicker")
    int dualwield$getAttackStrengthTicker();

    @Accessor("attackStrengthTicker")
    void dualwield$setAttackStrengthTicker(int ticks);

    @Accessor("itemSwapTicker")
    int dualwield$getItemSwapTicker();

    @Accessor("itemSwapTicker")
    void dualwield$setItemSwapTicker(int ticks);
}
