package com.lucaciuc.trueluck;

import net.minecraft.server.level.ServerLevel;

public interface TrialSpawnerStateAccess {
    void trueluck$shortenCooldownTick();

    float trueluck$getMaxDetectedPlayerLuck(ServerLevel level);
}
