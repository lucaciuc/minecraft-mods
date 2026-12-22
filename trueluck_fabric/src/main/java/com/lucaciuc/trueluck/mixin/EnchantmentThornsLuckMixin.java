package com.lucaciuc.trueluck.mixin;

import com.lucaciuc.trueluck.TrueLuckHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Exposes the Thorns wearer's positive Luck during Thorns' post-attack trigger check.
 */
@Mixin(Enchantment.class)
public abstract class EnchantmentThornsLuckMixin {
    @Shadow
    public abstract net.minecraft.network.chat.Component description();

    @Inject(
            method = "doPostAttack(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/enchantment/EnchantedItemInUse;Lnet/minecraft/world/item/enchantment/EnchantmentTarget;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;)V",
            at = @At("HEAD")
    )
    private void trueluck$pushThornsLuck(
            ServerLevel level,
            int enchantmentLevel,
            EnchantedItemInUse itemInUse,
            EnchantmentTarget enchanted,
            Entity target,
            DamageSource damageSource,
            CallbackInfo ci
    ) {
        if (enchanted == EnchantmentTarget.VICTIM
                && itemInUse != null
                && itemInUse.owner() instanceof Player player
                && this.description().getContents() instanceof TranslatableContents tc
                && "enchantment.minecraft.thorns".equals(tc.getKey())) {
            float luck = player.getLuck();
            if (luck > 0.0f) {
                TrueLuckHelper.THORNS_LUCK.set(luck);
            }
        }
    }

    @Inject(
            method = "doPostAttack(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/enchantment/EnchantedItemInUse;Lnet/minecraft/world/item/enchantment/EnchantmentTarget;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;)V",
            at = @At("RETURN")
    )
    private void trueluck$popThornsLuck(
            ServerLevel level,
            int enchantmentLevel,
            EnchantedItemInUse itemInUse,
            EnchantmentTarget enchanted,
            Entity target,
            DamageSource damageSource,
            CallbackInfo ci
    ) {
        if (TrueLuckHelper.THORNS_LUCK.get() > 0.0f) {
            TrueLuckHelper.THORNS_LUCK.set(0.0f);
        }
    }
}
