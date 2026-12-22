package com.lucaciuc.bulkoresmelter;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;

public interface FurnaceClusterAccess {
    int BUTTON_TOGGLE_GROUP = 120;

    boolean bulkoresmelter$isGroupEnabled();

    int bulkoresmelter$getClusterSize();

    Container bulkoresmelter$getFurnaceContainer();

    Player bulkoresmelter$getOwnerPlayer();

    void bulkoresmelter$refreshClusterSize();
}
