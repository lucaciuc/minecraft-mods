package com.lucaciuc.pocketshulker.mixin;

import com.lucaciuc.pocketshulker.PocketShulkerAutoRefill;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class PlayerDropTrackerMixin {
    @Inject(method = "drop(Z)V", at = @At("HEAD"))
    private void pocketshulker$trackManualDrop(boolean dropStack, CallbackInfo ci) {
        PocketShulkerAutoRefill.markPlayerDropped((ServerPlayer) (Object) this);
    }
}
