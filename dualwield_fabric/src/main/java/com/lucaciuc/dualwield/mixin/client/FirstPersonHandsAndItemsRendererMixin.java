package com.lucaciuc.dualwield.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lucaciuc.dualwield.DualRanged;
import com.lucaciuc.dualwield.RangedClock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Holds the two weapons side by side, each with its own draw and with a kick on every shot. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class FirstPersonHandsAndItemsRendererMixin {
    @Unique
    private static final float dualwield$KICK_TICKS = 3.0F;

    @Unique
    private static boolean dualwield$isPair() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && DualRanged.isPair(player);
    }

    /** Skips the game's poses for using one weapon in the middle of the screen, which would put the two on top of each other. */
    @ModifyExpressionValue(
            method = "submitArmWithItem",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, target = "Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;isUsingItem:Z")
    )
    private boolean dualwield$skipSingleUsePose(boolean using) {
        LocalPlayer player = Minecraft.getInstance().player;
        return using && (player == null || !DualRanged.isUsingBoth(player));
    }

    /** Skips moving a loaded main hand crossbow to the middle, which only happens below this swing value. */
    @ModifyExpressionValue(method = "submitArmWithItem", at = @At(value = "CONSTANT", args = "floatValue=0.001"))
    private float dualwield$skipCentering(float swingLimit) {
        return dualwield$isPair() ? -1.0F : swingLimit;
    }

    @WrapOperation(
            method = "submitArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyItemSwingAnimation(Lnet/minecraft/world/InteractionHand;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/LivingEntity$SwingDescription;ILnet/minecraft/world/entity/HumanoidArm;)V"
            )
    )
    private void dualwield$pose(
            FirstPersonHandsAndItemsRenderer renderer,
            InteractionHand hand,
            float attack,
            PoseStack poseStack,
            LivingEntity.SwingDescription swing,
            int invert,
            HumanoidArm arm,
            Operation<Void> original,
            @Local(argsOnly = true) ItemStack stack,
            @Local(argsOnly = true, ordinal = 0) float partialTicks
    ) {
        original.call(renderer, hand, attack, poseStack, swing, invert, arm);
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (stack.is(Items.TRIDENT)) {
            if (DualRanged.isUsingBoth(player)) {
                dualwield$poseTrident(poseStack, invert, player.getTicksUsingItem() + partialTicks - 1.0F);
            }
            return;
        }
        if (!DualRanged.isPair(player)) {
            return;
        }
        RangedClock clock = DualRanged.clock(player);
        RangedClock.Weapon weapon = hand == InteractionHand.MAIN_HAND ? clock.main : clock.off;
        float sinceShot = player.tickCount - weapon.shotAt + partialTicks;
        float kick = sinceShot < 0.0F ? 0.0F : Math.max(1.0F - sinceShot / dualwield$KICK_TICKS, 0.0F);
        if (stack.is(Items.CROSSBOW)) {
            poseStack.translate(invert * -0.13F, kick * 0.015F, kick * 0.12F);
            poseStack.rotateDegrees(Axis.YP, invert * 10.0F);
            poseStack.rotateDegrees(Axis.XP, kick * 4.0F);
        } else if (DualRanged.isFiring(player)) {
            dualwield$poseBow(poseStack, invert, weapon.progress(partialTicks), kick);
        }
    }

    /** The game's pose for drawing a bow, a little further out. */
    @Unique
    private static void dualwield$poseBow(PoseStack poseStack, int invert, float draw, float kick) {
        poseStack.translate(invert * -0.16F, 0.18344387F, 0.15731531F + kick * 0.08F);
        poseStack.rotateDegrees(Axis.XP, -13.935F);
        poseStack.rotateDegrees(Axis.YP, invert * 35.3F);
        poseStack.rotateDegrees(Axis.ZP, invert * -9.785F);
        poseStack.translate(0.0F, 0.0F, draw * 0.04F);
        poseStack.scale(1.0F, 1.0F, 1.0F + draw * 0.2F);
        poseStack.rotateDegrees(Axis.YN, invert * 45.0F);
    }

    /** The game's pose for raising a trident, for both hands. */
    @Unique
    private static void dualwield$poseTrident(PoseStack poseStack, int invert, float ticks) {
        float power = Math.clamp(ticks / 10.0F, 0.0F, 1.0F);
        poseStack.translate(invert * -0.5F, 0.7F, 0.1F);
        poseStack.rotateDegrees(Axis.XP, -55.0F);
        poseStack.rotateDegrees(Axis.YP, invert * 35.3F);
        poseStack.rotateDegrees(Axis.ZP, invert * -9.785F);
        if (power > 0.1F) {
            poseStack.translate(0.0F, Mth.sin((ticks - 0.1F) * 1.3F) * (power - 0.1F) * 0.004F, 0.0F);
        }
        poseStack.translate(0.0F, 0.0F, power * 0.2F);
        poseStack.scale(1.0F, 1.0F, 1.0F + power * 0.2F);
        poseStack.rotateDegrees(Axis.YN, invert * 45.0F);
    }
}
