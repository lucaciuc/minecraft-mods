package com.lucaciuc.rarehorsebreeding.mixin;

import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractHorse.class)
public interface AbstractHorseInvoker {
    @Invoker("canParent")
    boolean rarehorsebreeding$canParent();

    @Invoker("setOffspringAttributes")
    void rarehorsebreeding$setOffspringAttributes(AgeableMob partner, AbstractHorse baby);
}
