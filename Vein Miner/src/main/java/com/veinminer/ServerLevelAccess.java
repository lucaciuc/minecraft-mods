package com.veinminer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Direct chunk-break notification bridge on {@link net.minecraft.server.level.ServerLevel}
 * for batched vein/shape removal (avoids redundant getChunkAt + getBlockState readbacks and
 * skips POI HashMap probes for guaranteed non-POI blocks).
 */
public interface ServerLevelAccess {
    void veinminer$fastNotifyBlockCleared(BlockPos pos, BlockState oldState, BlockState airState, boolean chunkTicking, boolean mayBePoi);
}
