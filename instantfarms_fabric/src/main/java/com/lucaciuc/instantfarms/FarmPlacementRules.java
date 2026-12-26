package com.lucaciuc.instantfarms;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Shared placement safety rule used identically by both the client 3D wireframe preview
 * and server-side validation: clears harmless foliage/snow, refuses every solid block.
 */
public final class FarmPlacementRules {
    private FarmPlacementRules() {
    }

    public static boolean isReplaceable(BlockState state) {
        if (state == null || state.isAir()) {
            return true;
        }
        if (!state.getFluidState().isEmpty()) {
            return false; // water would run into the farm and stop it
        }
        if (state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN)
                || state.is(Blocks.DEAD_BUSH)
                || state.is(Blocks.SNOW)
                || state.is(Blocks.PINK_PETALS)
                || state.is(Blocks.WILDFLOWERS)
                || state.is(Blocks.LEAF_LITTER)) {
            return true;
        }
        return state.is(BlockTags.FLOWERS) || state.is(BlockTags.REPLACEABLE_BY_TREES);
    }
}
