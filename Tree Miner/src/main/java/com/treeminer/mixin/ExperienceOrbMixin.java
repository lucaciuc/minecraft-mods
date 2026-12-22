package com.treeminer.mixin;

import com.treeminer.TreeMiningLogic;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ExperienceOrb.class)
public abstract class ExperienceOrbMixin {
    @Inject(method = "awardWithDirection", at = @At("HEAD"), cancellable = true)
    private static void treeminer$captureTreeXp(ServerLevel level, Vec3 pos, Vec3 dir, int amount, CallbackInfo ci) {
        if (TreeMiningLogic.tryCaptureTreeXp(level, amount)) {
            ci.cancel();
        }
    }
}
