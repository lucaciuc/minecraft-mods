package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Goat.class)
public abstract class GoatLuckMixin {
    /**
     * Boosts Screaming Goat chance on natural spawn (base 2% -&gt; up to 22% at Luck X).
     */
    @Inject(method = "finalizeSpawn", at = @At("RETURN"))
    private void trueluck$boostScreamingSpawn(
            ServerLevelAccessor level,
            DifficultyInstance difficulty,
            EntitySpawnReason reason,
            SpawnGroupData groupData,
            CallbackInfoReturnable<SpawnGroupData> cir
    ) {
        Goat self = (Goat) (Object) this;
        if (!self.isScreamingGoat()) {
            float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level.getLevel(), self, 128.0);
            if (luck > 0.0f && self.getRandom().nextFloat() < Math.min(0.20f, luck * 0.02f)) {
                self.setScreamingGoat(true);
            }
        }
    }

    /**
     * Boosts Screaming Goat chance when breeding goats near a lucky player.
     */
    @ModifyReturnValue(method = "getBreedOffspring(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/AgeableMob;)Lnet/minecraft/world/entity/animal/goat/Goat;", at = @At("RETURN"))
    private Goat trueluck$boostScreamingBreed(Goat baby, ServerLevel level, AgeableMob partner) {
        if (baby != null && !baby.isScreamingGoat()) {
            Goat self = (Goat) (Object) this;
            float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, self, 24.0);
            if (luck > 0.0f && self.getRandom().nextFloat() < Math.min(0.20f, luck * 0.02f)) {
                baby.setScreamingGoat(true);
            }
        }
        return baby;
    }
}
