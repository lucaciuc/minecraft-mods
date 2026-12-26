package com.lucaciuc.rarehorsebreeding.mixin;

import com.lucaciuc.rarehorsebreeding.RareBreeding;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Animal.class)
public abstract class AnimalMixin {
    @Inject(method = "finalizeSpawnChildFromBreeding", at = @At("HEAD"))
    private void rarehorsebreeding$prepareFoal(ServerLevel level, Animal partner, AgeableMob child, CallbackInfo ci) {
        RareBreeding.onBred((Animal) (Object) this, partner, child);
    }
}
