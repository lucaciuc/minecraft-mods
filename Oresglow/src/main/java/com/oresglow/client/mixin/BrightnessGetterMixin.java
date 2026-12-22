package com.oresglow.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.oresglow.OresglowState;
import com.oresglow.client.OresglowLightCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Illuminates particles, chests, shulkers, signs, and other block entities with our
 * client-only wall-occluded radiant ore light without touching ServerLevel or Sodium LevelSlice.
 */
@Mixin(LightCoordsUtil.BrightnessGetter.class)
public interface BrightnessGetterMixin {
    @ModifyReturnValue(method = "lambda$static$0", at = @At("RETURN"))
    private static int oresglow$applyRadiantWorldLight(int original, BlockAndLightGetter getter, BlockPos pos) {
        if (!OresglowState.enabled || !OresglowState.radiantMode || !(getter instanceof ClientLevel level)) {
            return original;
        }
        int origBlock = LightCoordsUtil.block(original);
        if (origBlock >= 15) {
            return original;
        }
        int rad = OresglowLightCache.getBlockLight(level, pos.getX(), pos.getY(), pos.getZ());
        return rad > origBlock ? LightCoordsUtil.withBlock(original, rad) : original;
    }
}
