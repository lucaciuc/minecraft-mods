package com.lucaciuc.dualwield.mixin.client;

import com.lucaciuc.dualwield.DualAimState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
public abstract class AvatarRenderStateMixin implements DualAimState {
    @Unique
    private boolean dualwield$aiming;

    @Override
    public boolean dualwield$isAiming() {
        return this.dualwield$aiming;
    }

    @Override
    public void dualwield$setAiming(boolean aiming) {
        this.dualwield$aiming = aiming;
    }
}
