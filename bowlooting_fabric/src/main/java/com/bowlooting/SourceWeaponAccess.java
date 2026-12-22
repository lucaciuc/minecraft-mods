package com.bowlooting;

import net.minecraft.world.item.ItemStack;

/** Stores the originating Bow or Crossbow weapon stack on fireworks and redirected projectiles. */
public interface SourceWeaponAccess {
    ItemStack bowlooting$getSourceWeapon();

    void bowlooting$setSourceWeapon(ItemStack stack);
}
