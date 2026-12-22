package com.tradepredictor.mixin;

import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.trading.MerchantOffers;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reads an AbstractVillager's raw {@code offers} field without triggering lazy offer generation or RNG consumption.
 */
@Mixin(AbstractVillager.class)
public interface AbstractVillagerAccessor {
    @Accessor("offers")
    @Nullable MerchantOffers tradepredictor$getRawOffers();
}
