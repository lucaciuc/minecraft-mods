package com.lucaciuc.remotestorage.mixin;

import com.lucaciuc.remotestorage.RemoteStorageService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
public abstract class BlockItemPlaceMixin {
    @Inject(method = "place", at = @At("RETURN"))
    private void remotestorage$indexOnPlace(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (!cir.getReturnValue().consumesAction()) {
            return;
        }
        if (context.getLevel() instanceof ServerLevel serverLevel) {
            if (RemoteStorageService.isTrackableBlock(serverLevel.getBlockState(context.getClickedPos()))) {
                RemoteStorageService.indexLoadedContainer(serverLevel, context.getClickedPos());
            }
        }
    }
}
