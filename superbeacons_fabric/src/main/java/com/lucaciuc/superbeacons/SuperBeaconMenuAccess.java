package com.lucaciuc.superbeacons;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.ContainerLevelAccess;

public interface SuperBeaconMenuAccess {
    Container superbeacons$getPaymentContainer();
    ContainerLevelAccess superbeacons$getAccess();
}
