package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Sheep.class)
public abstract class SheepLuckMixin {
    @Inject(method = "finalizeSpawn", at = @At("HEAD"))
    private void trueluck$pushSheepLuck(
            ServerLevelAccessor level,
            DifficultyInstance difficulty,
            EntitySpawnReason reason,
            SpawnGroupData groupData,
            CallbackInfoReturnable<SpawnGroupData> cir
    ) {
        Sheep self = (Sheep) (Object) this;
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level.getLevel(), self, 128.0);
        if (luck > 0.0f) {
            TrueLuckHelper.SHEEP_SPAWN_LUCK.set(luck);
        }
    }

    @Inject(method = "finalizeSpawn", at = @At("RETURN"))
    private void trueluck$popSheepLuck(
            ServerLevelAccessor level,
            DifficultyInstance difficulty,
            EntitySpawnReason reason,
            SpawnGroupData groupData,
            CallbackInfoReturnable<SpawnGroupData> cir
    ) {
        if (TrueLuckHelper.SHEEP_SPAWN_LUCK.get() > 0.0f) {
            TrueLuckHelper.SHEEP_SPAWN_LUCK.set(0.0f);
        }
    }
}
