package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.loot.LootParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PiglinAi.class)
public abstract class PiglinAiLuckMixin {
    @WrapOperation(
            method = "getBarterResponseItems",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;create(Lnet/minecraft/util/context/ContextKeySet;)Lnet/minecraft/world/level/storage/loot/LootParams;"
            )
    )
    private static LootParams trueluck$applyNearestPlayerLuck(
            LootParams.Builder builder,
            ContextKeySet keySet,
            Operation<LootParams> original,
            @Local(argsOnly = true) Piglin piglin
    ) {
        Player nearest = piglin.level().getNearestPlayer(piglin, 16.0);
        if (nearest != null) {
            float luck = nearest.getLuck();
            if (luck > 0.0f) {
                builder.withLuck(luck);
            }
        }
        return original.call(builder, keySet);
    }
}
