package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Block.class)
public abstract class BlockXpLuckMixin {
    /**
     * Grants a chance to double mining / ore / spawner block XP orbs near lucky players (5% per Luck level, cap 50%).
     */
    @ModifyVariable(method = "popExperience", at = @At("HEAD"), argsOnly = true, index = 3)
    private int trueluck$chanceDoubleBlockXp(int xp, ServerLevel level, BlockPos pos, int origXp) {
        if (xp <= 0) {
            return xp;
        }
        float luck = TrueLuckHelper.getMaxNearbyPlayerLuck(level, pos, 32.0);
        if (luck > 0.0f && level.getRandom().nextFloat() < Math.min(0.50f, luck * 0.05f)) {
            return xp * 2;
        }
        return xp;
    }
}
