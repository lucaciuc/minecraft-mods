package com.veinminer.mixin;

import com.veinminer.ServerLevelAccess;
import com.veinminer.VeinMiningLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Batches {@link ServerLevel#sendBlockUpdated} mob-navigation path checks during large vein breaks
 * and provides a direct fast-clear notification bridge for {@link VeinMiningLogic}.
 * Keeps client block-change sync and {@link PathTypeCache} invalidation per block while suppressing
 * repeated per-block scans over every navigating mob (compatible with both Vanilla and Lithium).
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin implements ServerLevelAccess {
    @Shadow
    @Final
    private PathTypeCache pathTypesByPosCache;

    @Shadow
    public abstract ServerChunkCache getChunkSource();

    @Shadow
    public abstract void updatePOIOnBlockStateChange(BlockPos pos, BlockState oldState, BlockState newState);

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"), cancellable = true)
    private void veinminer$batchNavigationUpdates(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        if (VeinMiningLogic.isSuppressingBlockUpdateNavigation((ServerLevel) (Object) this)) {
            this.getChunkSource().blockChanged(pos);
            this.pathTypesByPosCache.invalidate(pos);
            ci.cancel();
        }
    }

    @Override
    public void veinminer$fastNotifyBlockCleared(BlockPos pos, BlockState oldState, BlockState airState, boolean chunkTicking, boolean mayBePoi) {
        if (chunkTicking) {
            this.getChunkSource().blockChanged(pos);
            this.pathTypesByPosCache.invalidate(pos);
        }
        if (mayBePoi) {
            this.updatePOIOnBlockStateChange(pos, oldState, airState);
        }
    }
}
