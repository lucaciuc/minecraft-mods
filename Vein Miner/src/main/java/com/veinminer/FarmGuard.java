package com.veinminer;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.function.BiPredicate;

/**
 * Asks Instant Farms, if it is installed, whether a block is part of a placed farm. Vein Miner breaks most of its
 * blocks without a break event of their own, so those blocks have to be checked here.
 */
final class FarmGuard {
    private static final String SHARED_CHECK = "instantfarms:is_farm_block";
    private static BiPredicate<Level, BlockPos> check;
    private static boolean lookedUp;

    private FarmGuard() {
    }

    /** Only called while a world runs, so every mod has already started and shared what it wants to share. */
    @SuppressWarnings("unchecked")
    static boolean isFarmBlock(Level level, BlockPos pos) {
        if (!lookedUp) {
            lookedUp = true;
            if (FabricLoader.getInstance().getObjectShare().get(SHARED_CHECK) instanceof BiPredicate<?, ?> shared) {
                check = (BiPredicate<Level, BlockPos>) shared;
            }
        }
        return check != null && check.test(level, pos);
    }
}
