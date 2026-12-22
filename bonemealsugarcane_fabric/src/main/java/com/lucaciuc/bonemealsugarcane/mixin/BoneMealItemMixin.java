package com.lucaciuc.bonemealsugarcane.mixin;

import com.lucaciuc.bonemealsugarcane.UniversalBonemealHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BoneMealItem.class)
public abstract class BoneMealItemMixin {

    @Unique
    private static final ThreadLocal<Boolean> BONEMEALSUGARCANE_SNEAKING = ThreadLocal.withInitial(() -> false);

    @Inject(method = "useOn", at = @At("HEAD"))
    private void bonemealsugarcane$captureSneakState(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        Player player = context.getPlayer();
        BONEMEALSUGARCANE_SNEAKING.set(player != null && player.isSecondaryUseActive());
    }

    @Inject(method = "useOn", at = @At("RETURN"))
    private void bonemealsugarcane$clearSneakState(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        BONEMEALSUGARCANE_SNEAKING.remove();
    }

    @Inject(method = "growCrop", at = @At("HEAD"), cancellable = true)
    private static void bonemealsugarcane$beforeGrowCrop(ItemStack stack, Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (UniversalBonemealHandler.tryOverrideBonemeal(stack, level, pos, BONEMEALSUGARCANE_SNEAKING.get())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "growCrop", at = @At("RETURN"), cancellable = true)
    private static void bonemealsugarcane$afterGrowCrop(ItemStack stack, Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue()) {
            if (UniversalBonemealHandler.tryFallbackBonemeal(stack, level, pos, BONEMEALSUGARCANE_SNEAKING.get())) {
                cir.setReturnValue(true);
            }
        }
    }
}
