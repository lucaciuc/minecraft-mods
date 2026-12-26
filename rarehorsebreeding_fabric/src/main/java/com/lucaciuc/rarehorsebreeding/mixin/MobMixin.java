package com.lucaciuc.rarehorsebreeding.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.ZombieHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Mob.class)
public abstract class MobMixin {
    /** Horse armor keeps a Zombie Horse from burning, but a foal can not wear any and would never live to grow up. */
    @ModifyReturnValue(method = "isSunBurnTick", at = @At("RETURN"))
    private boolean rarehorsebreeding$foalsDoNotBurn(boolean burns) {
        return burns && !((Object) this instanceof ZombieHorse horse && horse.isBaby());
    }
}
