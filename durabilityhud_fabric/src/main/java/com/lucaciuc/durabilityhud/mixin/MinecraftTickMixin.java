package com.lucaciuc.durabilityhud.mixin;

import com.lucaciuc.durabilityhud.DurabilityHudModClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftTickMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void durabilityhud$onTick(CallbackInfo ci) {
        DurabilityHudModClient.onClientTick((Minecraft) (Object) this);
    }
}
