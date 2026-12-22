package com.treeminer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Direct chunk-break notification bridge on {@link net.minecraft.server.level.ServerLevel}
 * for batched tree clearing (avoids redundant getChunkAt + getBlockState readbacks and
 * skips POI HashMap probes for guaranteed non-POI log and leaf blocks).
 */
public interface ServerLevelAccess {
    void treeminer$fastNotifyBlockCleared(BlockPos pos, BlockState oldState, BlockState airState, boolean chunkTicking, boolean mayBePoi);
}
