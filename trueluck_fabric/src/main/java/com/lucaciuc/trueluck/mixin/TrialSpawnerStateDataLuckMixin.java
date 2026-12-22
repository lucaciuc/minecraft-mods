package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.trueluck.TrialSpawnerStateAccess;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import net.minecraft.world.level.storage.loot.LootParams;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;
import java.util.UUID;

@Mixin(TrialSpawnerStateData.class)
public abstract class TrialSpawnerStateDataLuckMixin implements TrialSpawnerStateAccess {
    @Shadow
    long cooldownEndsAt;

    @Shadow
    @Final
    Set<UUID> detectedPlayers;

    @Override
    public void trueluck$shortenCooldownTick() {
        if (this.cooldownEndsAt > 0L) {
            this.cooldownEndsAt--;
        }
    }

    @Override
    public float trueluck$getMaxDetectedPlayerLuck(ServerLevel level) {
        if (level == null || this.detectedPlayers == null || this.detectedPlayers.isEmpty()) {
            return 0.0f;
        }
        float best = 0.0f;
        for (UUID id : this.detectedPlayers) {
            Player p = level.getPlayerByUUID(id);
            if (p != null && p.isAlive() && !p.isSpectator()) {
                float luck = p.getLuck();
                if (luck > best) {
                    best = luck;
                }
            }
        }
        return best;
    }

    /**
     * Injects nearby player Luck into Ominous Trial Spawner item-spawner dispensing tables.
     */
    @WrapOperation(
            method = "getDispensingItems",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;create(Lnet/minecraft/util/context/ContextKeySet;)Lnet/minecraft/world/level/storage/loot/LootParams;"
            )
    )
    private LootParams trueluck$passOminousDispensingLuck(
            LootParams.Builder builder,
            ContextKeySet keySet,
            Operation<LootParams> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos
    ) {
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 32.0);
        if (luck > 0.0f) {
            builder.withLuck(luck);
        }
        return original.call(builder, keySet);
    }
}
