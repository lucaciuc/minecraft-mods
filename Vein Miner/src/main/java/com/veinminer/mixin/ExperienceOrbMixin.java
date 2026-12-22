package com.veinminer.mixin;

import com.veinminer.VeinMiningLogic;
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
    private static void veinminer$captureVeinXp(ServerLevel level, Vec3 pos, Vec3 dir, int amount, CallbackInfo ci) {
        if (VeinMiningLogic.tryCaptureVeinXp(level, amount)) {
            ci.cancel();
        }
    }

    @Inject(method = "merge", at = @At("HEAD"))
    private void veinminer$onMerge(ExperienceOrb other, CallbackInfo ci) {
        VeinMiningLogic.onEntityMerged(other, (ExperienceOrb) (Object) this);
    }
}
