package com.potionupgrade.mixin;

import com.potionupgrade.HeroStacking;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Applies compound Hero of the Village discounts across multiple raid victories. */
@Mixin(Villager.class)
public abstract class VillagerMixin {

    @ModifyVariable(
            method = "updateSpecialPrices",
            at = @At("STORE"),
            ordinal = 0
    )
    private double potionupgrade$applyStackedHeroDiscount(double vanillaDiscount, Player player) {
        return HeroStacking.getEffectiveDiscount(player, vanillaDiscount);
    }
}
