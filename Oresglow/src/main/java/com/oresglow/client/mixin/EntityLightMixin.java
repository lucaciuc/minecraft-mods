package com.oresglow.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.oresglow.OresglowState;
import com.oresglow.client.OresglowLightCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Illuminates mobs, dropped items, projectiles, players, and first-person held hands/tools
 * with our client-only wall-occluded radiant ore light. Zero server mutation, ~0 FPS cost.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityLightMixin<T extends Entity> {
    @ModifyReturnValue(method = "getBlockLightLevel", at = @At("RETURN"))
    private int oresglow$applyRadiantEntityLight(int original, T entity, BlockPos pos) {
        if (original >= 15 || !OresglowState.enabled || !OresglowState.radiantMode) {
            return original;
        }
        if (!(entity.level() instanceof ClientLevel level)) {
            return original;
        }
        int rad = OresglowLightCache.getBlockLight(level, pos.getX(), pos.getY(), pos.getZ());
        return rad > original ? rad : original;
    }
}
