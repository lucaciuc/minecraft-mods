package com.lucaciuc.leashvillagers.mixin;

import net.minecraft.world.entity.npc.villager.AbstractVillager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows leads to attach directly to Villagers (and Wandering Traders) via vanilla
 * {@code Mob.checkAndHandleImportantInteractions}, without opening the trading UI.
 */
@Mixin(AbstractVillager.class)
public abstract class AbstractVillagerMixin {
    @Inject(method = "canBeLeashed", at = @At("HEAD"), cancellable = true)
    private void leashvillagers$allowLead(CallbackInfoReturnable<Boolean> cir) {
        AbstractVillager self = (AbstractVillager) (Object) this;
        if (self.isAlive()) {
            cir.setReturnValue(true);
        }
    }
}
