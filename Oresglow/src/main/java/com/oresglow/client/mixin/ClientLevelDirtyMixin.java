package com.oresglow.client.mixin;

import com.oresglow.OresglowCache;
import com.oresglow.OresglowState;
import com.oresglow.client.OresglowLightCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * When a glowing ore or nearby occluding block is placed or mined in Radiant mode,
 * refreshes neighboring chunk sections and invalidates the entity light cache immediately
 * so both terrain and mob/item lighting react in real time with zero lingering artifacts.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelDirtyMixin {
    @Shadow
    public abstract void setSectionDirtyWithNeighbors(int sectionX, int sectionY, int sectionZ);

    @Inject(method = "setBlocksDirty", at = @At("TAIL"))
    private void oresglow$refreshNeighborSectionsOnOreChange(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        if (!OresglowState.enabled || !OresglowState.radiantMode) {
            return;
        }
        int sx = pos.getX() >> 4;
        int sy = pos.getY() >> 4;
        int sz = pos.getZ() >> 4;
        if (OresglowCache.isGlowing(oldState) != OresglowCache.isGlowing(newState)) {
            OresglowLightCache.invalidateWithNeighbors(sx, sy, sz);
            this.setSectionDirtyWithNeighbors(sx, sy, sz);
        } else if (oldState.isSolidRender() != newState.isSolidRender()
                || oldState.getLightDampening() != newState.getLightDampening()) {
            if (OresglowLightCache.hasLightNear(sx, sy, sz)) {
                OresglowLightCache.invalidateWithNeighbors(sx, sy, sz);
                this.setSectionDirtyWithNeighbors(sx, sy, sz);
            }
        }
    }
}
