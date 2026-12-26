package com.lucaciuc.dualwield.mixin;

import com.lucaciuc.dualwield.DualConfig;
import com.lucaciuc.dualwield.DualRanged;
import com.lucaciuc.dualwield.HurtCooldown;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
public abstract class AbstractArrowMixin {
    /** The game removes stuck arrows at an age of 1200 ticks. */
    @Unique
    private static final int dualwield$LAST_TEN_SECONDS = 1000;

    @Shadow
    public AbstractArrow.Pickup pickup;
    @Shadow
    private int life;

    @Inject(method = "onHitEntity", at = @At("HEAD"))
    private void dualwield$everyArrowHurts(EntityHitResult hit, CallbackInfo ci) {
        if (DualConfig.get().everyArrowHurtsMobs && this.dualwield$fromPair()) {
            HurtCooldown.clear(hit.getEntity());
        }
    }

    /** Arrows nobody can pick up (Infinity, extra Multishot arrows) go after 10 seconds, not 60, so they do not pile up in thousands. */
    @Inject(method = "tickDespawn", at = @At("HEAD"))
    private void dualwield$clearSooner(CallbackInfo ci) {
        if (this.life < dualwield$LAST_TEN_SECONDS && this.pickup != AbstractArrow.Pickup.ALLOWED && this.dualwield$fromPair()) {
            this.life = dualwield$LAST_TEN_SECONDS;
        }
    }

    @Unique
    private boolean dualwield$fromPair() {
        return ((Entity) (Object) this).entityTags().contains(DualRanged.PAIR_TAG);
    }
}
