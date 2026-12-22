package com.lucaciuc.remotestorage.mixin;

import com.lucaciuc.remotestorage.RemoteStorageService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ChestBlockEntity.class, BarrelBlockEntity.class, ShulkerBoxBlockEntity.class})
public abstract class ContainerCloseMixin {
    @Inject(method = "stopOpen", at = @At("TAIL"))
    private void remotestorage$refreshSnapshotOnClose(ContainerUser user, CallbackInfo ci) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel serverLevel) {
            RemoteStorageService.indexLoadedContainer(serverLevel, self.getBlockPos());
        }
    }
}
