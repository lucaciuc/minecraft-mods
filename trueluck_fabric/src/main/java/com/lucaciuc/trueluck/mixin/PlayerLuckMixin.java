package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
public abstract class PlayerLuckMixin {
    /**
     * Carrying a Rabbit's Foot anywhere in the inventory or offhand grants a flat passive +1 Luck charm bonus.
     */
    @ModifyReturnValue(method = "getLuck", at = @At("RETURN"))
    private float trueluck$rabbitsFootCharm(float original) {
        Player self = (Player) (Object) this;
        if (TrueLuckHelper.hasRabbitsFoot(self)) {
            return original + 1.0f;
        }
        return original;
    }

    /**
     * Charged melee attacks have a chance for a lucky critical bonus (+25% damage).
     */
    @WrapOperation(
            method = "attack",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"
            )
    )
    private boolean trueluck$luckyCombatCrit(
            Entity target,
            DamageSource source,
            float damage,
            Operation<Boolean> original
    ) {
        Player self = (Player) (Object) this;
        if (!self.level().isClientSide() && damage > 0.0f) {
            float luck = self.getLuck();
            if (luck > 0.0f && self.getAttackStrengthScale(0.5f) > 0.9f) {
                float critChance = Math.min(0.30f, luck * 0.03f);
                if (self.getRandom().nextFloat() < critChance) {
                    boolean hit = original.call(target, source, damage * 1.25f);
                    if (hit && self.level() instanceof ServerLevel sl) {
                        sl.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY(0.6), target.getZ(), 6, 0.25, 0.25, 0.25, 0.05);
                    }
                    return hit;
                }
            }
        }
        return original.call(target, source, damage);
    }
}
