package com.lucaciuc.daysleep.mixin;

import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows sleeping in beds during the day wherever the Overworld {@link BedRule.Rule#WHEN_DARK} rule applies,
 * leaving Nether and End {@link BedRule.Rule#NEVER} explosion behavior untouched.
 */
@Mixin(BedRule.class)
public abstract class BedRuleMixin {
    @Shadow
    @Final
    private BedRule.Rule canSleep;

    @Inject(method = "canSleep", at = @At("HEAD"), cancellable = true)
    private void daysleep$allowDaytimeSleep(Level level, CallbackInfoReturnable<Boolean> cir) {
        if (this.canSleep == BedRule.Rule.WHEN_DARK) {
            cir.setReturnValue(true);
        }
    }
}
