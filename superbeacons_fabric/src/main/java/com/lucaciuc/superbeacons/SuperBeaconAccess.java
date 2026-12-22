package com.lucaciuc.superbeacons;

import net.minecraft.server.level.ServerPlayer;

public interface SuperBeaconAccess {
    int superbeacons$getEffectMask();
    int superbeacons$getChosenLevel();
    long superbeacons$getEffectOverrides();
    int superbeacons$getRange();
    int superbeacons$getMaxLevel();
    int superbeacons$getLevels();
    void superbeacons$setConfiguration(int effectMask, int chosenLevel, long effectOverrides);
    void superbeacons$syncToPlayer(ServerPlayer player);
}
