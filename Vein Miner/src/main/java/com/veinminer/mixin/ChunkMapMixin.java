package com.veinminer.mixin;

import com.veinminer.ChunkMapAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin implements ChunkMapAccess {
    @Shadow
    private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

    @Override
    public Long2ObjectLinkedOpenHashMap<ChunkHolder> veinminer$getVisibleChunkMap() {
        return this.visibleChunkMap;
    }
}
