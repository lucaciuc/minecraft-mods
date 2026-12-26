package com.lucaciuc.dualwield;

/** Added to the render state of players: whether both arms point their crossbows forward. */
public interface DualAimState {
    boolean dualwield$isAiming();

    void dualwield$setAiming(boolean aiming);
}
