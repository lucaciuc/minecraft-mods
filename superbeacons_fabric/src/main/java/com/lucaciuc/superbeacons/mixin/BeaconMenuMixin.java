package com.lucaciuc.superbeacons.mixin;

import com.lucaciuc.superbeacons.SuperBeaconMenuAccess;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(BeaconMenu.class)
public abstract class BeaconMenuMixin implements SuperBeaconMenuAccess {
    @Shadow
    @Final
    private Container beacon;

    @Shadow
    @Final
    private ContainerLevelAccess access;

    @Override
    public Container superbeacons$getPaymentContainer() {
        return this.beacon;
    }

    @Override
    public ContainerLevelAccess superbeacons$getAccess() {
        return this.access;
    }
}
