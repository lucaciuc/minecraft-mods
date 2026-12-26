package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lucaciuc.dualwield.DualAimState;
import com.lucaciuc.dualwield.DualRanged;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.CrossbowItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
    /** The game's poses for these weapons decide over both arms, so a pair starts from the plain one. */
    @ModifyReturnValue(
            method = "getArmPose(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/world/entity/HumanoidArm;)Lnet/minecraft/client/model/HumanoidModel$ArmPose;",
            at = @At("RETURN")
    )
    private static HumanoidModel.ArmPose dualwield$oneHanded(HumanoidModel.ArmPose original, Avatar avatar, HumanoidArm arm) {
        return DualRanged.isPair(avatar) || DualRanged.isUsingBoth(avatar) ? HumanoidModel.ArmPose.ITEM : original;
    }

    @Inject(
            method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL")
    )
    private void dualwield$aim(Avatar avatar, AvatarRenderState state, float partialTicks, CallbackInfo ci) {
        boolean loaded = DualRanged.isPair(avatar)
                && (CrossbowItem.isCharged(avatar.getMainHandItem()) || CrossbowItem.isCharged(avatar.getOffhandItem()));
        ((DualAimState) state).dualwield$setAiming(loaded || DualRanged.isUsingBoth(avatar));
    }
}
