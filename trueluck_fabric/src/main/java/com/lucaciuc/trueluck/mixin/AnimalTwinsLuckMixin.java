package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Animal.class)
public abstract class AnimalTwinsLuckMixin {
    @Shadow
    public abstract ServerPlayer getLoveCause();

    /**
     * Grants a chance for twin baby animals when breeding (5% per Luck level, capped at 50%).
     */
    @Inject(method = "spawnChildFromBreeding", at = @At("TAIL"))
    private void trueluck$chanceForTwins(ServerLevel level, Animal partner, CallbackInfo ci) {
        if (TrueLuckHelper.IN_TWIN_SPAWN.get()) {
            return;
        }
        Animal self = (Animal) (Object) this;
        ServerPlayer player = this.getLoveCause();
        if (player == null) {
            player = partner.getLoveCause();
        }
        float luck = player != null ? player.getLuck() : TrueLuckHelper.getMaxNearbyPlayerLuck(level, self, 16.0);
        if (luck <= 0.0f) {
            return;
        }
        float twinChance = Math.min(0.50f, luck * 0.05f);
        if (self.getRandom().nextFloat() >= twinChance) {
            return;
        }
        TrueLuckHelper.IN_TWIN_SPAWN.set(true);
        try {
            AgeableMob twin = self.getBreedOffspring(level, partner);
            if (twin != null) {
                twin.setBaby(true);
                double ox = (self.getRandom().nextDouble() - 0.5) * 0.6;
                double oz = (self.getRandom().nextDouble() - 0.5) * 0.6;
                twin.snapTo(self.getX() + ox, self.getY(), self.getZ() + oz, 0.0f, 0.0f);
                // The game's own step for a newborn. Mods like Rare Horse Breeding make the foal tame there.
                self.finalizeSpawnChildFromBreeding(level, partner, twin);
                level.addFreshEntityWithPassengers(twin);
            }
        } finally {
            TrueLuckHelper.IN_TWIN_SPAWN.set(false);
        }
    }
}
