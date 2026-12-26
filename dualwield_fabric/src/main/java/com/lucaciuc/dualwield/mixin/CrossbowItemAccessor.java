package com.lucaciuc.dualwield.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(CrossbowItem.class)
public interface CrossbowItemAccessor {
    @Invoker("tryLoadProjectiles")
    static boolean dualwield$tryLoadProjectiles(LivingEntity shooter, ItemStack heldItem) {
        throw new AssertionError();
    }

    @Invoker("getShootingPower")
    static float dualwield$getShootingPower(ChargedProjectiles projectiles) {
        throw new AssertionError();
    }

    @Invoker("getChargingSounds")
    static CrossbowItem.ChargingSounds dualwield$getChargingSounds(ItemStack itemStack) {
        throw new AssertionError();
    }
}
