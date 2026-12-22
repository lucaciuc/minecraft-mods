package com.veinminer;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;

/**
 * Direct read-only access to {@link net.minecraft.server.level.ChunkMap}'s visible loaded chunk map
 * so large-radius Automine scans can iterate only loaded chunks without probing thousands of unloaded coordinates.
 */
public interface ChunkMapAccess {
    Long2ObjectLinkedOpenHashMap<ChunkHolder> veinminer$getVisibleChunkMap();
}
