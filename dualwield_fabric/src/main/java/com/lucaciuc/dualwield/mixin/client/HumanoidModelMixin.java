package com.lucaciuc.dualwield.mixin.client;

import com.lucaciuc.dualwield.DualAimState;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Poses each arm for the weapon it holds, with the angles the game uses for the arm that holds a single one. */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {
    @Shadow
    @Final
    public ModelPart head;
    @Shadow
    @Final
    public ModelPart rightArm;
    @Shadow
    @Final
    public ModelPart leftArm;

    @Inject(method = "poseRightArm", at = @At("HEAD"), cancellable = true)
    private void dualwield$aimRight(HumanoidRenderState state, CallbackInfo ci) {
        this.dualwield$aim(state, this.rightArm, state.rightHandItemStack, -1.0F, ci);
    }

    @Inject(method = "poseLeftArm", at = @At("HEAD"), cancellable = true)
    private void dualwield$aimLeft(HumanoidRenderState state, CallbackInfo ci) {
        this.dualwield$aim(state, this.leftArm, state.leftHandItemStack, 1.0F, ci);
    }

    @Unique
    private void dualwield$aim(HumanoidRenderState state, ModelPart arm, ItemStack weapon, float inward, CallbackInfo ci) {
        if (!(state instanceof DualAimState dual) || !dual.dualwield$isAiming()) {
            return;
        }
        if (weapon.is(Items.TRIDENT)) {
            arm.xRot = arm.xRot * 0.5F - (float) Math.PI;
            arm.yRot = 0.0F;
        } else {
            boolean bow = weapon.is(Items.BOW);
            arm.xRot = this.head.xRot - (float) (Math.PI / 2) + (bow ? 0.0F : 0.1F);
            arm.yRot = this.head.yRot + inward * (bow ? 0.1F : 0.3F);
        }
        ci.cancel();
    }
}
