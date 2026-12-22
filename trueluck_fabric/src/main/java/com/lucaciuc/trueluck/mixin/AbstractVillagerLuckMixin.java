package com.lucaciuc.trueluck.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.level.storage.loot.LootParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Passes the nearest lucky player's Luck (within 32 blocks) into Villager and Wandering Trader offer rolls.
 */
@Mixin(AbstractVillager.class)
public abstract class AbstractVillagerLuckMixin {
    @WrapOperation(
            method = "addOffersFromTradeSet",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;create(Lnet/minecraft/util/context/ContextKeySet;)Lnet/minecraft/world/level/storage/loot/LootParams;"
            )
    )
    private LootParams trueluck$passPlayerLuckToTrades(
            LootParams.Builder builder,
            ContextKeySet keySet,
            Operation<LootParams> original
    ) {
        AbstractVillager self = (AbstractVillager) (Object) this;
        float luck = TrueLuckHelper.getNearestPlayerLuck(self.level(), self, 32.0);
        if (luck > 0.0f) {
            builder.withLuck(luck);
        }
        return original.call(builder, keySet);
    }
}
