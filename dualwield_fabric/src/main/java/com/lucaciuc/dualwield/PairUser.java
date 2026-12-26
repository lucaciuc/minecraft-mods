package com.lucaciuc.dualwield;

import net.minecraft.world.entity.player.Player;

/** Added to every player. */
public interface PairUser {
    PairState dualwield$state();

    static PairState state(Player player) {
        return ((PairUser) player).dualwield$state();
    }
}
